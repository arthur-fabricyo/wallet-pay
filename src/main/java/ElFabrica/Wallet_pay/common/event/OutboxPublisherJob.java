package ElFabrica.Wallet_pay.common.event;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Publishes pending outbox rows (at-least-once).
 *
 * <p>Rows are claimed in one short statement ({@code for update skip locked}) that pushes their {@code available_at}
 * forward by a lease, so no transaction or row lock is held while talking to the broker and several instances can run
 * the job at once. A row whose publish fails waits with exponential backoff; after {@code maxAttempts} failures, or
 * if it cannot be read into an event, it is parked ({@code parked_at}) and no longer blocks the rows behind it.
 * Ordering is best effort: rows are published in creation order within a run, but a row waiting for a retry is
 * overtaken by newer ones.
 */
@Component
@EnableConfigurationProperties(OutboxProperties.class)
public class OutboxPublisherJob {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisherJob.class);
    private static final int MAX_ERROR_LENGTH = 1000;

    private final JdbcClient jdbcClient;
    private final JsonMapper jsonMapper;
    private final EventPublisher publisher;
    private final Clock clock;
    private final OutboxProperties properties;
    private final EventMetrics metrics;

    public OutboxPublisherJob(JdbcClient jdbcClient, JsonMapper jsonMapper, EventPublisher publisher, Clock clock,
                              OutboxProperties properties, EventMetrics metrics) {
        this.jdbcClient = jdbcClient;
        this.jsonMapper = jsonMapper;
        this.publisher = publisher;
        this.clock = clock;
        this.properties = properties;
        this.metrics = metrics;
    }

    /**
     * Publishes one batch in creation order. A broker failure stops the batch (the rest is released for the next run);
     * an unreadable row is parked and the batch goes on. Returns how many rows went out.
     */
    public int publishPending() {
        List<OutboxRow> rows = claim();
        int published = 0;
        for (int i = 0; i < rows.size(); i++) {
            OutboxRow row = rows.get(i);

            DomainEvent event;
            try {
                event = toEvent(row);
            } catch (RuntimeException e) {
                park(row, e, EventMetrics.ParkReason.UNREADABLE);
                continue;
            }

            long started = System.nanoTime();
            try {
                publisher.publish(event);
            } catch (RuntimeException e) {
                metrics.publishFailed(row.eventType(), Duration.ofNanos(System.nanoTime() - started));
                recordFailure(row, e);
                release(rows.subList(i + 1, rows.size()));
                break;
            }
            Duration publishDuration = Duration.ofNanos(System.nanoTime() - started);

            markPublished(row.id());
            metrics.published(row.eventType(), publishDuration, Duration.between(row.createdAt(), clock.instant()));
            published++;
        }
        return published;
    }

    private List<OutboxRow> claim() {
        Instant now = clock.instant();
        return jdbcClient.sql("""
                        with claimed as (
                            select id from outbox_events
                            where published_at is null and parked_at is null and available_at <= :now
                            order by created_at, id
                            limit :limit
                            for update skip locked
                        )
                        update outbox_events o
                        set available_at = :leaseUntil
                        from claimed
                        where o.id = claimed.id
                        returning o.id, o.event_type, o.aggregate_id, o.payload::text as payload, o.request_id,
                                  o.created_at, o.attempts
                        """)
                .param("now", utc(now))
                .param("leaseUntil", utc(now.plus(properties.lease())))
                .param("limit", properties.batchSize())
                .query(this::mapRow)
                .list()
                .stream()
                .sorted(Comparator.comparing(OutboxRow::createdAt).thenComparing(OutboxRow::id))
                .toList();
    }

    private OutboxRow mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new OutboxRow(
                rs.getObject("id", UUID.class),
                rs.getString("event_type"),
                rs.getObject("aggregate_id", UUID.class),
                rs.getString("payload"),
                rs.getString("request_id"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                rs.getInt("attempts"));
    }

    private DomainEvent toEvent(OutboxRow row) {
        return new DomainEvent(row.id(), row.eventType(), row.createdAt(), row.aggregateId(), row.requestId(),
                jsonMapper.readTree(row.payload()));
    }

    private void markPublished(UUID id) {
        Instant now = clock.instant();
        jdbcClient.sql("update outbox_events set published_at = :now, available_at = :now where id = :id")
                .param("now", utc(now))
                .param("id", id)
                .update();
    }

    private void recordFailure(OutboxRow row, RuntimeException e) {
        int attempts = row.attempts() + 1;
        if (attempts >= properties.maxAttempts()) {
            park(row, e, EventMetrics.ParkReason.MAX_ATTEMPTS);
            return;
        }
        Instant retryAt = clock.instant().plus(properties.backoffAfter(attempts));
        jdbcClient.sql("""
                        update outbox_events
                        set attempts = :attempts, last_error = :error, available_at = :retryAt
                        where id = :id
                        """)
                .param("attempts", attempts)
                .param("error", errorMessage(e))
                .param("retryAt", utc(retryAt))
                .param("id", row.id())
                .update();
        log.warn("Failed to publish outbox event {} (attempt {}/{}), retrying at {}: {}",
                row.id(), attempts, properties.maxAttempts(), retryAt, e.toString());
    }

    private void park(OutboxRow row, RuntimeException e, EventMetrics.ParkReason reason) {
        metrics.parked(row.eventType(), reason);
        Instant now = clock.instant();
        jdbcClient.sql("""
                        update outbox_events
                        set attempts = attempts + 1, last_error = :error, parked_at = :now, available_at = :now
                        where id = :id
                        """)
                .param("error", errorMessage(e))
                .param("now", utc(now))
                .param("id", row.id())
                .update();
        log.error("Parked outbox event {} ({}) after {} attempt(s); it will not be published: {}",
                row.id(), row.eventType(), row.attempts() + 1, e.toString());
    }

    /** Gives back rows claimed but not tried in this run, so the next run does not wait for the lease to expire. */
    private void release(List<OutboxRow> rows) {
        if (rows.isEmpty()) {
            return;
        }
        jdbcClient.sql("""
                        update outbox_events set available_at = :now
                        where id in (:ids) and published_at is null and parked_at is null
                        """)
                .param("now", utc(clock.instant()))
                .param("ids", rows.stream().map(OutboxRow::id).toList())
                .update();
    }

    private static String errorMessage(RuntimeException e) {
        String message = e.getClass().getSimpleName() + ": " + e.getMessage();
        return message.length() > MAX_ERROR_LENGTH ? message.substring(0, MAX_ERROR_LENGTH) : message;
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private record OutboxRow(UUID id, String eventType, UUID aggregateId, String payload, String requestId,
                             Instant createdAt, int attempts) {
    }
}
