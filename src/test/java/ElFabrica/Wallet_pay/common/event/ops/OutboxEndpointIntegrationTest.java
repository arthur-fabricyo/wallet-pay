package ElFabrica.Wallet_pay.common.event.ops;

import static org.assertj.core.api.Assertions.assertThat;

import ElFabrica.Wallet_pay.common.event.DomainEvent;
import ElFabrica.Wallet_pay.common.event.FailedEventsMonitor;
import ElFabrica.Wallet_pay.common.event.OutboxPublisherJob;
import ElFabrica.Wallet_pay.common.event.OutboxRecorder;
import ElFabrica.Wallet_pay.support.AbstractIntegrationTest;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.actuate.endpoint.web.WebEndpointResponse;
import tools.jackson.databind.json.JsonMapper;

class OutboxEndpointIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private OutboxEndpoint endpoint;

    @Autowired
    private OutboxRecorder recorder;

    @Autowired
    private OutboxPublisherJob job;

    @Autowired
    private FailedEventsMonitor monitor;

    @Autowired
    private MeterRegistry meterRegistry;

    @Autowired
    private JsonMapper jsonMapper;

    private UUID record(String type) {
        DomainEvent event = new DomainEvent(UUID.randomUUID(), type, Instant.now(), UUID.randomUUID(), "req-1",
                jsonMapper.valueToTree(Map.of("k", "v")));
        transactionTemplate.executeWithoutResult(status -> recorder.record(event));
        return event.eventId();
    }

    private void park(UUID id) {
        jdbcTemplate.update("""
                update outbox_events set parked_at = now(), attempts = 5, last_error = 'broker down' where id = ?
                """, id);
    }

    @Test
    void reportShowsCountsAndParkedEvents() {
        Instant base = Instant.parse("2026-01-01T10:00:00Z");
        clock.setInstant(base);
        record("Pending");
        UUID parkedId = record("Stuck");
        park(parkedId);
        clock.setInstant(base.plusSeconds(90));

        OutboxEndpoint.OutboxReport report = endpoint.report(null);

        assertThat(report.pending()).isEqualTo(1);
        assertThat(report.parked()).isEqualTo(1);
        assertThat(report.oldestPendingAgeSeconds()).isEqualTo(90);
        assertThat(report.parkedEvents()).singleElement().satisfies(parked -> {
            assertThat(parked.id()).isEqualTo(parkedId);
            assertThat(parked.eventType()).isEqualTo("Stuck");
            assertThat(parked.attempts()).isEqualTo(5);
            assertThat(parked.lastError()).isEqualTo("broker down");
            assertThat(parked.requestId()).isEqualTo("req-1");
        });
    }

    @Test
    void requeuedEventIsPublishedAgain() {
        UUID id = record("Stuck");
        park(id);
        assertThat(job.publishPending()).isZero();

        WebEndpointResponse<Map<String, Object>> response = endpoint.requeue(id);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(jdbcTemplate.queryForMap("select attempts, parked_at from outbox_events where id = ?", id))
                .containsEntry("attempts", 0)
                .containsEntry("parked_at", null);
        assertThat(job.publishPending()).isEqualTo(1);
    }

    @Test
    void requeueOfUnknownOrNotParkedEventIsNotFound() {
        UUID pending = record("Pending");

        assertThat(endpoint.requeue(UUID.randomUUID()).getStatus()).isEqualTo(404);
        assertThat(endpoint.requeue(pending).getStatus()).isEqualTo(404);
    }

    @Test
    void limitIsClamped() {
        assertThat(OutboxEndpoint.clamp(null)).isEqualTo(OutboxEndpoint.DEFAULT_LIMIT);
        assertThat(OutboxEndpoint.clamp(0)).isEqualTo(OutboxEndpoint.DEFAULT_LIMIT);
        assertThat(OutboxEndpoint.clamp(10)).isEqualTo(10);
        assertThat(OutboxEndpoint.clamp(10_000)).isEqualTo(OutboxEndpoint.MAX_LIMIT);
    }

    @Test
    void monitorPublishesOutboxGauges() {
        record("Pending");
        park(record("Stuck"));
        park(record("Stuck"));

        monitor.check();

        assertThat(meterRegistry.get("walletpay.outbox.parked").gauge().value()).isEqualTo(2);
        assertThat(meterRegistry.get("walletpay.outbox.pending").gauge().value()).isEqualTo(1);
    }
}
