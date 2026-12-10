package ElFabrica.Wallet_pay.notification.repository;

import ElFabrica.Wallet_pay.notification.NotificationChannelType;
import ElFabrica.Wallet_pay.notification.NotificationFrequency;
import ElFabrica.Wallet_pay.notification.NotificationType;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class NotificationPreferenceRepository {

    public record StoredChannel(boolean enabled, NotificationFrequency frequency) {
    }

    private final JdbcClient jdbcClient;

    public NotificationPreferenceRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /** Explicit choices only; channels without a row are absent (the caller applies the channel default). */
    public Map<NotificationChannelType, StoredChannel> findByUserId(UUID userId) {
        Map<NotificationChannelType, StoredChannel> result = new EnumMap<>(NotificationChannelType.class);
        jdbcClient.sql("select channel, enabled, frequency from notification_preferences where user_id = :userId")
                .param("userId", userId)
                .query((rs, row) -> {
                    result.put(NotificationChannelType.valueOf(rs.getString("channel")), new StoredChannel(
                            rs.getBoolean("enabled"), NotificationFrequency.valueOf(rs.getString("frequency"))));
                    return row;
                })
                .list();
        return result;
    }

    /** A null frequency keeps the stored one (IMMEDIATE for a new row). */
    public void upsert(UUID userId, NotificationChannelType channel, boolean enabled,
                       NotificationFrequency frequency, Instant now) {
        jdbcClient.sql("""
                        insert into notification_preferences
                            (id, user_id, channel, enabled, frequency, created_at, updated_at)
                        values (:id, :userId, :channel, :enabled, coalesce(:frequency, 'IMMEDIATE'), :now, :now)
                        on conflict (user_id, channel)
                        do update set enabled = excluded.enabled,
                                      frequency = coalesce(:frequency, notification_preferences.frequency),
                                      updated_at = excluded.updated_at
                        """)
                .param("id", UUID.randomUUID())
                .param("userId", userId)
                .param("channel", channel.name())
                .param("enabled", enabled)
                .param("frequency", frequency == null ? null : frequency.name(), java.sql.Types.VARCHAR)
                .param("now", now.atOffset(ZoneOffset.UTC))
                .update();
    }

    /** Explicit choices only; types without a row are absent (the caller applies the type default). */
    public Map<NotificationType, Boolean> findTypesByUserId(UUID userId) {
        Map<NotificationType, Boolean> result = new EnumMap<>(NotificationType.class);
        jdbcClient.sql("select type, enabled from notification_type_preferences where user_id = :userId")
                .param("userId", userId)
                .query((rs, row) -> {
                    result.put(NotificationType.valueOf(rs.getString("type")), rs.getBoolean("enabled"));
                    return row;
                })
                .list();
        return result;
    }

    public void upsertType(UUID userId, NotificationType type, boolean enabled, Instant now) {
        jdbcClient.sql("""
                        insert into notification_type_preferences (id, user_id, type, enabled, created_at, updated_at)
                        values (:id, :userId, :type, :enabled, :now, :now)
                        on conflict (user_id, type)
                        do update set enabled = excluded.enabled, updated_at = excluded.updated_at
                        """)
                .param("id", UUID.randomUUID())
                .param("userId", userId)
                .param("type", type.name())
                .param("enabled", enabled)
                .param("now", now.atOffset(ZoneOffset.UTC))
                .update();
    }

    /** Users whose e-mail is enabled and set to the daily digest. */
    public List<UUID> findDailyDigestUsers() {
        return jdbcClient.sql("""
                        select user_id from notification_preferences
                        where channel = 'EMAIL' and enabled and frequency = 'DAILY_DIGEST'
                        order by user_id
                        """)
                .query(UUID.class)
                .list();
    }
}
