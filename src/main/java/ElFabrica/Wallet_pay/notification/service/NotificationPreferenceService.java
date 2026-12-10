package ElFabrica.Wallet_pay.notification.service;

import ElFabrica.Wallet_pay.notification.NotificationChannelType;
import ElFabrica.Wallet_pay.notification.NotificationFrequency;
import ElFabrica.Wallet_pay.notification.NotificationType;
import ElFabrica.Wallet_pay.notification.repository.NotificationHistoryRepository;
import ElFabrica.Wallet_pay.notification.repository.NotificationPreferenceRepository;
import ElFabrica.Wallet_pay.notification.repository.NotificationPreferenceRepository.StoredChannel;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationPreferenceService {

    public record ChannelPreference(NotificationChannelType channel, boolean enabled,
                                    NotificationFrequency frequency) {
    }

    public record TypePreference(NotificationType type, boolean enabled, boolean userControllable) {
    }

    private final NotificationPreferenceRepository repository;
    private final NotificationHistoryRepository history;
    private final Clock clock;

    public NotificationPreferenceService(NotificationPreferenceRepository repository,
                                         NotificationHistoryRepository history, Clock clock) {
        this.repository = repository;
        this.history = history;
        this.clock = clock;
    }

    /**
     * Channels that deliver this kind of notification right now: none when the type is muted; the enabled channels
     * otherwise, minus those set to a digest.
     */
    @Transactional(readOnly = true)
    public Set<NotificationChannelType> immediateChannels(UUID userId, NotificationType type) {
        if (!isTypeEnabled(userId, type)) {
            return EnumSet.noneOf(NotificationChannelType.class);
        }
        Set<NotificationChannelType> channels = EnumSet.noneOf(NotificationChannelType.class);
        for (ChannelPreference preference : list(userId)) {
            if (preference.enabled() && preference.frequency() == NotificationFrequency.IMMEDIATE) {
                channels.add(preference.channel());
            }
        }
        return channels;
    }

    @Transactional(readOnly = true)
    public boolean isTypeEnabled(UUID userId, NotificationType type) {
        return !type.userControllable()
                || repository.findTypesByUserId(userId).getOrDefault(type, type.defaultEnabled());
    }

    @Transactional(readOnly = true)
    public List<ChannelPreference> list(UUID userId) {
        Map<NotificationChannelType, StoredChannel> stored = repository.findByUserId(userId);
        return Arrays.stream(NotificationChannelType.values())
                .map(channel -> {
                    StoredChannel row = stored.get(channel);
                    return row == null
                            ? new ChannelPreference(channel, channel.defaultEnabled(), NotificationFrequency.IMMEDIATE)
                            : new ChannelPreference(channel, row.enabled(), row.frequency());
                })
                .toList();
    }

    /** A null frequency keeps the current one. */
    @Transactional
    public ChannelPreference update(UUID userId, NotificationChannelType channel, boolean enabled,
                                    NotificationFrequency frequency) {
        if (!channel.userControllable()) {
            throw new InvalidNotificationPreferenceException("Canal " + channel.name() + " nao pode ser alterado");
        }
        Instant now = clock.instant();
        boolean startsDigest = frequency == NotificationFrequency.DAILY_DIGEST
                && currentFrequency(userId, channel) != NotificationFrequency.DAILY_DIGEST;
        repository.upsert(userId, channel, enabled, frequency, now);
        if (startsDigest) {
            // The first digest starts now: what came before was already e-mailed one by one.
            history.markDigestSent(userId, now);
        }
        return list(userId).stream().filter(preference -> preference.channel() == channel).findFirst()
                .orElseThrow();
    }

    private NotificationFrequency currentFrequency(UUID userId, NotificationChannelType channel) {
        StoredChannel stored = repository.findByUserId(userId).get(channel);
        return stored == null ? NotificationFrequency.IMMEDIATE : stored.frequency();
    }

    @Transactional(readOnly = true)
    public List<TypePreference> listTypes(UUID userId) {
        Map<NotificationType, Boolean> stored = repository.findTypesByUserId(userId);
        return Arrays.stream(NotificationType.values())
                .map(type -> new TypePreference(type,
                        !type.userControllable() || stored.getOrDefault(type, type.defaultEnabled()),
                        type.userControllable()))
                .toList();
    }

    @Transactional
    public TypePreference updateType(UUID userId, NotificationType type, boolean enabled) {
        if (!type.userControllable()) {
            throw new InvalidNotificationPreferenceException("Tipo " + type.name() + " nao pode ser alterado");
        }
        repository.upsertType(userId, type, enabled, clock.instant());
        return new TypePreference(type, enabled, true);
    }
}
