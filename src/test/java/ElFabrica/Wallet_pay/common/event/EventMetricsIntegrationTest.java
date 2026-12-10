package ElFabrica.Wallet_pay.common.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import ElFabrica.Wallet_pay.common.event.rabbit.RabbitEventPublisher;
import ElFabrica.Wallet_pay.support.AbstractIntegrationTest;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import tools.jackson.databind.json.JsonMapper;

@Import(EventMetricsIntegrationTest.Config.class)
class EventMetricsIntegrationTest extends AbstractIntegrationTest {

    /** Outbox side: fails for chosen event types. Broker side: the real Rabbit publisher, used directly. */
    static class SelectivePublisher implements EventPublisher {
        final Set<String> failingTypes = ConcurrentHashMap.newKeySet();

        @Override
        public void publish(DomainEvent event) {
            if (failingTypes.contains(event.type())) {
                throw new IllegalStateException("broker down");
            }
        }
    }

    static class MetricsHandler implements EventHandler {
        @Override
        public String consumerName() {
            return "metrics-test";
        }

        @Override
        public String eventType() {
            return "MetricsConsumed";
        }

        @Override
        public void handle(DomainEvent event) {
            if (event.payload().path("fail").asBoolean()) {
                throw new IllegalStateException("handler down");
            }
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean
        @Primary
        SelectivePublisher selectivePublisher() {
            return new SelectivePublisher();
        }

        @Bean
        MetricsHandler metricsHandler() {
            return new MetricsHandler();
        }
    }

    @Autowired
    private SelectivePublisher publisher;

    @Autowired
    private RabbitEventPublisher rabbitPublisher;

    @Autowired
    private OutboxRecorder recorder;

    @Autowired
    private OutboxPublisherJob job;

    @Autowired
    private OutboxProperties properties;

    @Autowired
    private MeterRegistry registry;

    @Autowired
    private JsonMapper jsonMapper;

    @BeforeEach
    void reset() {
        publisher.failingTypes.clear();
    }

    private String uniqueType() {
        return "Metrics" + UUID.randomUUID().toString().substring(0, 8);
    }

    private DomainEvent event(String type, Map<String, Object> payload) {
        return new DomainEvent(UUID.randomUUID(), type, Instant.now(), UUID.randomUUID(), null,
                jsonMapper.valueToTree(payload));
    }

    private double counter(String name, String... tags) {
        Counter counter = registry.find(name).tags(tags).counter();
        return counter == null ? 0 : counter.count();
    }

    private Timer timer(String name, String... tags) {
        return registry.find(name).tags(tags).timer();
    }

    @Test
    void publishedEventIsCountedWithItsOutboxDelay() {
        String type = uniqueType();
        Instant recordedAt = Instant.parse("2026-01-01T10:00:00Z");
        clock.setInstant(recordedAt);
        transactionTemplate.executeWithoutResult(status -> recorder.record(event(type, Map.of())));

        clock.setInstant(recordedAt.plusSeconds(7));
        assertThat(job.publishPending()).isEqualTo(1);

        assertThat(counter("walletpay.outbox.published", "type", type)).isEqualTo(1);
        assertThat(timer("walletpay.outbox.publish.duration", "type", type, "outcome", "success").count())
                .isEqualTo(1);
        Timer delay = timer("walletpay.outbox.delay", "type", type);
        assertThat(delay.count()).isEqualTo(1);
        assertThat(delay.max(TimeUnit.SECONDS)).isEqualTo(7);
    }

    @Test
    void failedAttemptsAndParkingAreCounted() {
        String type = uniqueType();
        Instant now = Instant.parse("2026-01-01T10:00:00Z");
        clock.setInstant(now);
        transactionTemplate.executeWithoutResult(status -> recorder.record(event(type, Map.of())));
        publisher.failingTypes.add(type);

        for (int attempt = 1; attempt <= properties.maxAttempts(); attempt++) {
            job.publishPending();
            now = now.plus(properties.maxBackoff());
            clock.setInstant(now);
        }

        assertThat(counter("walletpay.outbox.publish.failures", "type", type)).isEqualTo(properties.maxAttempts());
        assertThat(timer("walletpay.outbox.publish.duration", "type", type, "outcome", "failure").count())
                .isEqualTo(properties.maxAttempts());
        assertThat(counter("walletpay.outbox.parked.events", "type", type, "reason", "max_attempts")).isEqualTo(1);
        assertThat(counter("walletpay.outbox.published", "type", type)).isZero();
    }

    @Test
    void unreadableRowIsCountedAsParked() {
        String type = uniqueType();
        DomainEvent event = event(type, Map.of());
        transactionTemplate.executeWithoutResult(status -> recorder.record(event));
        jdbcTemplate.update("update outbox_events set payload = cast(? as jsonb) where id = ?",
                "[".repeat(5000) + "]".repeat(5000), event.eventId());

        job.publishPending();

        assertThat(counter("walletpay.outbox.parked.events", "type", type, "reason", "unreadable")).isEqualTo(1);
    }

    @Test
    void handlerRunsAreTimedByOutcome() {
        rabbitPublisher.publish(event("MetricsConsumed", Map.of("fail", false)));
        rabbitPublisher.publish(event("MetricsConsumed", Map.of("fail", true)));

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
            Timer success = timer("walletpay.events.handled",
                    "consumer", "metrics-test", "type", "MetricsConsumed", "outcome", "success");
            Timer failure = timer("walletpay.events.handled",
                    "consumer", "metrics-test", "type", "MetricsConsumed", "outcome", "failure");
            assertThat(success).isNotNull();
            assertThat(success.count()).isGreaterThanOrEqualTo(1);
            assertThat(failure).isNotNull();
            assertThat(failure.count()).as("each delivery attempt counts").isGreaterThanOrEqualTo(1);
        });
    }
}
