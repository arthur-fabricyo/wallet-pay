package ElFabrica.Wallet_pay.common.event;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Inspection and manual recovery of outbox rows: counts, parked rows, and putting a parked row back in line. */
@Component
public class OutboxMaintenance {

    private static final Logger log = LoggerFactory.getLogger(OutboxMaintenance.class);

    private final JdbcClient jdbcClient;
    private final Clock clock;

    public OutboxMaintenance(JdbcClient jdbcClient, Clock clock) {
        this.jdbcClient = jdbcClient;
        this.clock = clock;
    }

    public record Summary(long pending, long parked, Duration oldestPendingAge) {
    }

    public record ParkedEvent(UUID id, String eventType, UUID aggregateId, String requestId, int attempts,
                              String lastError, Instant createdAt, Instant parkedAt) {
    }

    public Summary summary() {
        Instant now = clock.instant();
        return jdbcClient.sql("""
                        select count(*) filter (where parked_at is null) as pending,
                               count(*) filter (where parked_at is not null) as parked,
                               min(created_at) filter (where parked_at is null) as oldest_pending
                        from outbox_events
                        where published_at is null
                        """)
                .query((rs, row) -> {
                    OffsetDateTime oldest = rs.getObject("oldest_pending", OffsetDateTime.class);
                    Duration age = oldest == null ? Duration.ZERO : Duration.between(oldest.toInstant(), now);
                    return new Summary(rs.getLong("pending"), rs.getLong("parked"),
                            age.isNegative() ? Duration.ZERO : age);
                })
                .single();
    }

    /** Parked rows, most recently parked first. */
    public List<ParkedEvent> parked(int limit) {
        return jdbcClient.sql("""
                        select id, event_type, aggregate_id, request_id, attempts, last_error, created_at, parked_at
                        from outbox_events
                        where published_at is null and parked_at is not null
                        order by parked_at desc, id
                        limit :limit
                        """)
                .param("limit", limit)
                .query((rs, row) -> new ParkedEvent(
                        rs.getObject("id", UUID.class),
                        rs.getString("event_type"),
                        rs.getObject("aggregate_id", UUID.class),
                        rs.getString("request_id"),
                        rs.getInt("attempts"),
                        rs.getString("last_error"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                        rs.getObject("parked_at", OffsetDateTime.class).toInstant()))
                .list();
    }

    /**
     * Puts a parked row back in line with a fresh attempt budget. Returns false when there is no parked row with that
     * id (unknown, already published or not parked). The last error is kept for reference until the next attempt.
     */
    public boolean requeue(UUID id) {
        int updated = jdbcClient.sql("""
                        update outbox_events
                        set parked_at = null, attempts = 0, available_at = :now
                        where id = :id and published_at is null and parked_at is not null
                        """)
                .param("now", clock.instant().atOffset(ZoneOffset.UTC))
                .param("id", id)
                .update();
        if (updated == 1) {
            log.info("Parked outbox event {} requeued for publishing", id);
        }
        return updated == 1;
    }
}
