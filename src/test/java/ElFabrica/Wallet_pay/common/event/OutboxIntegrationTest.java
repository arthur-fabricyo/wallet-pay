package ElFabrica.Wallet_pay.common.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ElFabrica.Wallet_pay.support.AbstractIntegrationTest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.sql.Timestamp;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.IllegalTransactionStateException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Import(OutboxIntegrationTest.PublisherConfig.class)
class OutboxIntegrationTest extends AbstractIntegrationTest {

    static class ControllableEventPublisher implements EventPublisher {
        final List<DomainEvent> published = new CopyOnWriteArrayList<>();
        final AtomicBoolean failNext = new AtomicBoolean();
        final Set<UUID> alwaysFail = ConcurrentHashMap.newKeySet();

        @Override
        public void publish(DomainEvent event) {
            if (failNext.getAndSet(false) || alwaysFail.contains(event.eventId())) {
                throw new IllegalStateException("broker down");
            }
            published.add(event);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class PublisherConfig {
        @Bean
        @Primary
        ControllableEventPublisher controllableEventPublisher() {
            return new ControllableEventPublisher();
        }
    }

    @Autowired
    private OutboxRecorder outboxRecorder;

    @Autowired
    private OutboxPublisherJob job;

    @Autowired
    private ControllableEventPublisher publisher;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private OutboxProperties properties;

    @BeforeEach
    void resetPublisher() {
        publisher.published.clear();
        publisher.failNext.set(false);
        publisher.alwaysFail.clear();
    }

    private DomainEvent event(String type) {
        JsonNode payload = jsonMapper.valueToTree(Map.of("hello", "world"));
        return new DomainEvent(UUID.randomUUID(), type, Instant.now(), UUID.randomUUID(), null, payload);
    }

    private long rowCount() {
        return jdbcTemplate.queryForObject("select count(*) from outbox_events", Long.class);
    }

    @Test
    void recordsEventInsideTransaction() {
        DomainEvent event = event("Sample");

        transactionTemplate.executeWithoutResult(status -> outboxRecorder.record(event));

        assertThat(rowCount()).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from outbox_events where id = ? and published_at is null and event_type = 'Sample'",
                Long.class, event.eventId())).isEqualTo(1);
    }

    @Test
    void recordFailsOutsideTransaction() {
        assertThatThrownBy(() -> outboxRecorder.record(event("Sample")))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void rollbackLeavesNoEvent() {
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            outboxRecorder.record(event("Sample"));
            throw new IllegalStateException("rollback");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(rowCount()).isZero();
    }

    @Test
    void publishPendingPublishesAndMarksRows() {
        DomainEvent event = event("Sample");
        transactionTemplate.executeWithoutResult(status -> outboxRecorder.record(event));

        int count = job.publishPending();

        assertThat(count).isEqualTo(1);
        assertThat(publisher.published).singleElement().satisfies(published -> {
            assertThat(published.eventId()).isEqualTo(event.eventId());
            assertThat(published.type()).isEqualTo("Sample");
            assertThat(published.payload().path("hello").asString()).isEqualTo("world");
        });
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from outbox_events where published_at is not null", Long.class)).isEqualTo(1);
        assertThat(job.publishPending()).isZero();
    }

    @Test
    void brokerFailureKeepsRowAndRetriesAfterBackoff() {
        Instant start = Instant.parse("2026-01-01T10:00:00Z");
        clock.setInstant(start);
        DomainEvent event = event("Sample");
        transactionTemplate.executeWithoutResult(status -> outboxRecorder.record(event));
        publisher.failNext.set(true);

        assertThat(job.publishPending()).isZero();

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "select published_at, parked_at, attempts, last_error from outbox_events where id = ?",
                event.eventId());
        assertThat(row.get("published_at")).isNull();
        assertThat(row.get("parked_at")).isNull();
        assertThat(row.get("attempts")).isEqualTo(1);
        assertThat((String) row.get("last_error")).contains("broker down");

        clock.setInstant(start.plus(properties.initialBackoff()).minusMillis(1));
        assertThat(job.publishPending()).as("still waiting for the backoff").isZero();

        clock.setInstant(start.plus(properties.initialBackoff()));
        assertThat(job.publishPending()).isEqualTo(1);
        assertThat(publisher.published).hasSize(1);
        assertThat(jdbcTemplate.queryForObject(
                "select published_at is not null from outbox_events where id = ?", Boolean.class, event.eventId()))
                .isTrue();
    }

    @Test
    void publishesInCreationOrder() {
        List<DomainEvent> events = new ArrayList<>();
        Instant base = Instant.parse("2026-01-01T10:00:00Z");
        for (int i = 0; i < 3; i++) {
            DomainEvent event = event("Sample");
            events.add(event);
            clock.setInstant(base.plusSeconds(i));
            transactionTemplate.executeWithoutResult(status -> outboxRecorder.record(event));
        }

        job.publishPending();

        assertThat(publisher.published).extracting(DomainEvent::eventId)
                .containsExactlyElementsOf(events.stream().map(DomainEvent::eventId).toList());
    }

    @Test
    void fillsRequestIdFromMdcWhenMissing() {
        org.slf4j.MDC.put(ElFabrica.Wallet_pay.common.web.RequestIdFilter.MDC_KEY, "req-123");
        try {
            transactionTemplate.executeWithoutResult(status -> outboxRecorder.record(event("Sample")));
        } finally {
            org.slf4j.MDC.clear();
        }

        job.publishPending();

        assertThat(publisher.published).singleElement()
                .satisfies(published -> assertThat(published.requestId()).isEqualTo("req-123"));
    }

    @Test
    void parksRowAfterMaxAttemptsAndKeepsPublishingOthers() {
        Instant now = Instant.parse("2026-01-01T10:00:00Z");
        clock.setInstant(now);
        DomainEvent poison = event("Poison");
        transactionTemplate.executeWithoutResult(status -> outboxRecorder.record(poison));
        publisher.alwaysFail.add(poison.eventId());

        for (int attempt = 1; attempt <= properties.maxAttempts(); attempt++) {
            assertThat(job.publishPending()).isZero();
            now = now.plus(properties.maxBackoff());
            clock.setInstant(now);
        }

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "select published_at, parked_at, attempts from outbox_events where id = ?", poison.eventId());
        assertThat(row.get("published_at")).isNull();
        assertThat(row.get("parked_at")).isNotNull();
        assertThat(row.get("attempts")).isEqualTo(properties.maxAttempts());

        DomainEvent next = event("Sample");
        transactionTemplate.executeWithoutResult(status -> outboxRecorder.record(next));

        assertThat(job.publishPending()).isEqualTo(1);
        assertThat(publisher.published).extracting(DomainEvent::eventId).containsExactly(next.eventId());
    }

    @Test
    void failingRowWaitingForRetryDoesNotBlockNewerRows() {
        Instant start = Instant.parse("2026-01-01T10:00:00Z");
        clock.setInstant(start);
        DomainEvent first = event("Sample");
        transactionTemplate.executeWithoutResult(status -> outboxRecorder.record(first));
        publisher.failNext.set(true);
        assertThat(job.publishPending()).isZero();

        clock.setInstant(start.plusSeconds(1));
        DomainEvent second = event("Sample");
        transactionTemplate.executeWithoutResult(status -> outboxRecorder.record(second));

        assertThat(job.publishPending()).isEqualTo(1);
        assertThat(publisher.published).extracting(DomainEvent::eventId).containsExactly(second.eventId());
    }

    @Test
    void unreadableRowIsParkedWithoutBlockingTheBatch() {
        Instant base = Instant.parse("2026-01-01T10:00:00Z");
        clock.setInstant(base);
        DomainEvent unreadable = event("Unreadable");
        transactionTemplate.executeWithoutResult(status -> outboxRecorder.record(unreadable));
        // Valid jsonb for Postgres, but nested deeper than the JSON reader accepts.
        String tooDeep = "[".repeat(5000) + "]".repeat(5000);
        jdbcTemplate.update("update outbox_events set payload = cast(? as jsonb) where id = ?",
                tooDeep, unreadable.eventId());

        clock.setInstant(base.plusSeconds(1));
        DomainEvent ok = event("Sample");
        transactionTemplate.executeWithoutResult(status -> outboxRecorder.record(ok));

        assertThat(job.publishPending()).isEqualTo(1);
        assertThat(publisher.published).extracting(DomainEvent::eventId).containsExactly(ok.eventId());
        assertThat(jdbcTemplate.queryForObject(
                "select parked_at is not null from outbox_events where id = ?", Boolean.class, unreadable.eventId()))
                .isTrue();
    }

    @Test
    void claimedRowIsNotPickedUpAgainDuringTheLease() {
        Instant now = Instant.parse("2026-01-01T10:00:00Z");
        clock.setInstant(now);
        DomainEvent event = event("Sample");
        transactionTemplate.executeWithoutResult(status -> outboxRecorder.record(event));
        // Another instance claimed the row and is still publishing it.
        jdbcTemplate.update("update outbox_events set available_at = ? where id = ?",
                Timestamp.from(now.plus(properties.lease())), event.eventId());

        assertThat(job.publishPending()).isZero();

        clock.setInstant(now.plus(properties.lease()));
        assertThat(job.publishPending()).as("lease expired: the row is taken over").isEqualTo(1);
    }

    @Test
    void brokerFailureReleasesTheRestOfTheBatch() {
        Instant base = Instant.parse("2026-01-01T10:00:00Z");
        List<DomainEvent> events = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            DomainEvent event = event("Sample");
            events.add(event);
            clock.setInstant(base.plusSeconds(i));
            transactionTemplate.executeWithoutResult(status -> outboxRecorder.record(event));
        }
        publisher.failNext.set(true);

        assertThat(job.publishPending()).isZero();

        assertThat(job.publishPending()).as("rows after the failure are available right away").isEqualTo(2);
        assertThat(publisher.published).extracting(DomainEvent::eventId)
                .containsExactly(events.get(1).eventId(), events.get(2).eventId());
    }

    @Test
    void backoffDoublesUpToTheCeiling() {
        OutboxProperties props = new OutboxProperties(Duration.ofSeconds(2), 100, 5,
                Duration.ofSeconds(5), Duration.ofSeconds(30), Duration.ofMinutes(1));

        assertThat(props.backoffAfter(1)).hasSeconds(5);
        assertThat(props.backoffAfter(2)).hasSeconds(10);
        assertThat(props.backoffAfter(3)).hasSeconds(20);
        assertThat(props.backoffAfter(4)).hasSeconds(30);
        assertThat(props.backoffAfter(100)).hasSeconds(30);
    }
}
