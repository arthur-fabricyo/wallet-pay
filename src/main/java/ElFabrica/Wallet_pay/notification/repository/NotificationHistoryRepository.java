package ElFabrica.Wallet_pay.notification.repository;

import ElFabrica.Wallet_pay.notification.Notification;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class NotificationHistoryRepository {

    public record StoredNotification(UUID id, String kind, String title, String body, Instant createdAt,
                                     Instant readAt) {
    }

    private final JdbcClient jdbcClient;

    public NotificationHistoryRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /** Idempotent per (event, user): a redelivered event keeps the first row. */
    public void record(Notification notification, Instant now) {
        jdbcClient.sql("""
                        insert into notifications (id, event_id, user_id, kind, title, body, created_at)
                        values (:id, :eventId, :userId, :kind, :title, :body, :now)
                        on conflict (event_id, user_id) do nothing
                        """)
                .param("id", UUID.randomUUID())
                .param("eventId", notification.eventId())
                .param("userId", notification.userId())
                .param("kind", notification.kind())
                .param("title", notification.title())
                .param("body", notification.body())
                .param("now", now.atOffset(ZoneOffset.UTC))
                .update();
    }

    /** Newest first. */
    public List<StoredNotification> page(UUID userId, boolean unreadOnly, int page, int size) {
        return jdbcClient.sql("""
                        select id, kind, title, body, created_at, read_at from notifications
                        where user_id = :userId and (:unreadOnly = false or read_at is null)
                        order by created_at desc, id desc
                        limit :size offset :offset
                        """)
                .param("userId", userId)
                .param("unreadOnly", unreadOnly)
                .param("size", size)
                .param("offset", (long) page * size)
                .query((rs, row) -> new StoredNotification(
                        rs.getObject("id", UUID.class),
                        rs.getString("kind"),
                        rs.getString("title"),
                        rs.getString("body"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                        toInstant(rs.getObject("read_at", OffsetDateTime.class))))
                .list();
    }

    /** The user's notifications created in (after, upTo], oldest first, with their kind (for the daily digest). */
    public List<StoredNotification> createdBetween(UUID userId, Instant after, Instant upTo) {
        return jdbcClient.sql("""
                        select id, kind, title, body, created_at, read_at from notifications
                        where user_id = :userId and created_at > :after and created_at <= :upTo
                        order by created_at, id
                        """)
                .param("userId", userId)
                .param("after", after.atOffset(ZoneOffset.UTC))
                .param("upTo", upTo.atOffset(ZoneOffset.UTC))
                .query((rs, row) -> new StoredNotification(
                        rs.getObject("id", UUID.class),
                        rs.getString("kind"),
                        rs.getString("title"),
                        rs.getString("body"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                        toInstant(rs.getObject("read_at", OffsetDateTime.class))))
                .list();
    }

    public Optional<Instant> digestSentUntil(UUID userId) {
        return jdbcClient.sql("select sent_until from notification_digests where user_id = :userId")
                .param("userId", userId)
                .query(OffsetDateTime.class)
                .optional()
                .map(OffsetDateTime::toInstant);
    }

    public void markDigestSent(UUID userId, Instant upTo) {
        jdbcClient.sql("""
                        insert into notification_digests (user_id, sent_until) values (:userId, :upTo)
                        on conflict (user_id) do update set sent_until = excluded.sent_until
                        """)
                .param("userId", userId)
                .param("upTo", upTo.atOffset(ZoneOffset.UTC))
                .update();
    }

    public long count(UUID userId, boolean unreadOnly) {
        Long count = jdbcClient.sql("""
                        select count(*) from notifications
                        where user_id = :userId and (:unreadOnly = false or read_at is null)
                        """)
                .param("userId", userId)
                .param("unreadOnly", unreadOnly)
                .query(Long.class)
                .single();
        return count == null ? 0 : count;
    }

    /** Keeps the first read time. Returns false when the notification does not exist or belongs to someone else. */
    public boolean markRead(UUID id, UUID userId, Instant now) {
        return jdbcClient.sql("""
                        update notifications set read_at = coalesce(read_at, :now)
                        where id = :id and user_id = :userId
                        """)
                .param("id", id)
                .param("userId", userId)
                .param("now", now.atOffset(ZoneOffset.UTC))
                .update() > 0;
    }

    public int markAllRead(UUID userId, Instant now) {
        return jdbcClient.sql("update notifications set read_at = :now where user_id = :userId and read_at is null")
                .param("userId", userId)
                .param("now", now.atOffset(ZoneOffset.UTC))
                .update();
    }

    private static Instant toInstant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }
}
