package ElFabrica.Wallet_pay.common.event;

import static org.assertj.core.api.Assertions.assertThat;

import ElFabrica.Wallet_pay.support.AbstractIntegrationTest;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class EventRetentionJobIntegrationTest extends AbstractIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-06-01T12:00:00Z");

    @Autowired
    private EventRetentionJob job;

    @Autowired
    private EventRetentionProperties properties;

    private UUID outboxRow(Instant createdAt, Instant publishedAt, Instant parkedAt) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                        insert into outbox_events
                            (id, event_type, aggregate_id, payload, created_at, available_at, published_at, parked_at)
                        values (?, 'Sample', ?, '{}'::jsonb, ?, ?, ?, ?)
                        """,
                id, UUID.randomUUID(), ts(createdAt), ts(createdAt), ts(publishedAt), ts(parkedAt));
        return id;
    }

    private UUID delivery(Instant deliveredAt) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                        insert into notification_deliveries (id, event_id, user_id, channel, delivered_at)
                        values (?, ?, ?, 'PUSH', ?)
                        """,
                id, UUID.randomUUID(), UUID.randomUUID(), ts(deliveredAt));
        return id;
    }

    private static Timestamp ts(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    private boolean exists(String table, UUID id) {
        return jdbcTemplate.queryForObject("select count(*) from " + table + " where id = ?", Long.class, id) == 1;
    }

    @Test
    void defaultsAreThirtyAndNinetyDays() {
        assertThat(properties.publishedOutbox()).isEqualTo(Duration.ofDays(30));
        assertThat(properties.notificationDeliveries()).isEqualTo(Duration.ofDays(90));
    }

    @Test
    void removesOnlyPublishedOutboxRowsPastRetention() {
        clock.setInstant(NOW);
        Instant old = NOW.minus(Duration.ofDays(31));
        UUID oldPublished = outboxRow(old, old, null);
        UUID recentPublished = outboxRow(NOW.minus(Duration.ofDays(29)), NOW.minus(Duration.ofDays(29)), null);
        UUID oldPending = outboxRow(old, null, null);
        UUID oldParked = outboxRow(old, null, old);

        EventRetentionJob.Result result = job.purge();

        assertThat(result.outboxEvents()).isEqualTo(1);
        assertThat(exists("outbox_events", oldPublished)).isFalse();
        assertThat(exists("outbox_events", recentPublished)).isTrue();
        assertThat(exists("outbox_events", oldPending)).isTrue();
        assertThat(exists("outbox_events", oldParked)).isTrue();
    }

    @Test
    void removesNotificationDeliveriesPastRetention() {
        clock.setInstant(NOW);
        UUID old = delivery(NOW.minus(Duration.ofDays(91)));
        UUID recent = delivery(NOW.minus(Duration.ofDays(89)));

        EventRetentionJob.Result result = job.purge();

        assertThat(result.notificationDeliveries()).isEqualTo(1);
        assertThat(exists("notification_deliveries", old)).isFalse();
        assertThat(exists("notification_deliveries", recent)).isTrue();
    }

    @Test
    void deletesInBatchesUntilDone() {
        clock.setInstant(NOW);
        Instant old = NOW.minus(Duration.ofDays(40));
        int rows = EventRetentionJob.BATCH_SIZE + 5;
        jdbcTemplate.update("""
                        insert into outbox_events
                            (id, event_type, aggregate_id, payload, created_at, available_at, published_at)
                        select gen_random_uuid(), 'Sample', gen_random_uuid(), '{}'::jsonb, ?, ?, ?
                        from generate_series(1, ?)
                        """,
                ts(old), ts(old), ts(old), rows);

        assertThat(job.purge().outboxEvents()).isEqualTo(rows);
        assertThat(jdbcTemplate.queryForObject("select count(*) from outbox_events", Long.class)).isZero();
    }
}
