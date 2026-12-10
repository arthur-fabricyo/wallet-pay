package ElFabrica.Wallet_pay.notification.service;

import ElFabrica.Wallet_pay.common.email.EmailSender;
import ElFabrica.Wallet_pay.common.email.EmailTemplate;
import ElFabrica.Wallet_pay.common.worker.SingleInstanceJobLock;
import ElFabrica.Wallet_pay.common.worker.WorkersConfig;
import ElFabrica.Wallet_pay.notification.NotificationType;
import ElFabrica.Wallet_pay.notification.repository.NotificationHistoryRepository;
import ElFabrica.Wallet_pay.notification.repository.NotificationHistoryRepository.StoredNotification;
import ElFabrica.Wallet_pay.notification.repository.NotificationPreferenceRepository;
import ElFabrica.Wallet_pay.user.repository.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Once a day, e-mails each user whose e-mail is set to {@code DAILY_DIGEST} a summary of the notifications created
 * since their last digest (read from the history; muted types left out). A failed send does not advance the user's
 * mark, so the next run includes those notifications again. Runs on the maintenance workers, one instance at a time.
 */
@Component
public class NotificationDigestJob {

    /** How far back the first digest of a user looks. */
    static final Duration FIRST_DIGEST_WINDOW = Duration.ofDays(1);
    static final String SUBJECT = "Seu resumo diário do Wallet Pay";

    private static final Logger log = LoggerFactory.getLogger(NotificationDigestJob.class);

    private final NotificationPreferenceRepository preferenceRepository;
    private final NotificationPreferenceService preferences;
    private final NotificationHistoryRepository history;
    private final UserRepository userRepository;
    private final EmailSender emailSender;
    private final SingleInstanceJobLock lock;
    private final Clock clock;

    public NotificationDigestJob(NotificationPreferenceRepository preferenceRepository,
                                 NotificationPreferenceService preferences, NotificationHistoryRepository history,
                                 UserRepository userRepository, EmailSender emailSender, SingleInstanceJobLock lock,
                                 Clock clock) {
        this.preferenceRepository = preferenceRepository;
        this.preferences = preferences;
        this.history = history;
        this.userRepository = userRepository;
        this.emailSender = emailSender;
        this.lock = lock;
        this.clock = clock;
    }

    public record Result(int sent, int failed) {
    }

    @Scheduled(cron = "${walletpay.notifications.digest.cron:0 0 8 * * *}", zone = "America/Sao_Paulo",
            scheduler = WorkersConfig.MAINTENANCE)
    public void scheduledRun() {
        lock.runExclusively("notification-digest", this::run);
    }

    public Result run() {
        Instant upTo = clock.instant();
        int sent = 0;
        int failed = 0;
        for (UUID userId : preferenceRepository.findDailyDigestUsers()) {
            try {
                if (sendDigest(userId, upTo)) {
                    sent++;
                }
            } catch (RuntimeException e) {
                failed++;
                log.warn("Daily digest for user {} failed; it will be retried on the next run: {}", userId,
                        e.toString());
            }
        }
        log.info("Daily digest: {} sent, {} failed", sent, failed);
        return new Result(sent, failed);
    }

    private boolean sendDigest(UUID userId, Instant upTo) {
        Instant after = history.digestSentUntil(userId).orElse(upTo.minus(FIRST_DIGEST_WINDOW));
        List<StoredNotification> items = history.createdBetween(userId, after, upTo).stream()
                .filter(item -> preferences.isTypeEnabled(userId, NotificationType.of(item.kind())))
                .toList();
        boolean sending = !items.isEmpty();
        if (sending) {
            String to = userRepository.findById(userId)
                    .orElseThrow(() -> new IllegalStateException("Unknown user " + userId))
                    .getEmail();
            emailSender.send(EmailTemplate.titled("Seu resumo diário")
                    .paragraph(items.size() == 1 ? "Aconteceu 1 coisa na sua conta desde o último resumo:"
                            : "Aconteceram " + items.size() + " coisas na sua conta desde o último resumo:")
                    .items(items.stream().map(NotificationDigestJob::line).toList())
                    .footer("Você recebe este resumo porque escolheu receber as notificações por e-mail uma vez por"
                            + " dia. Para mudar, ajuste suas preferências no app.")
                    .to(to, SUBJECT));
        }
        history.markDigestSent(userId, upTo);
        return sending;
    }

    private static String line(StoredNotification item) {
        return NotificationText.dateTime(item.createdAt()) + " · " + item.title() + ": " + item.body();
    }
}
