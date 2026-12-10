package ElFabrica.Wallet_pay.notification.service;

import ElFabrica.Wallet_pay.notification.repository.NotificationHistoryRepository;
import ElFabrica.Wallet_pay.notification.repository.NotificationHistoryRepository.StoredNotification;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class NotificationHistoryService {

    public static final int MAX_SIZE = 100;

    public record HistoryPage(int page, int size, long totalElements, int totalPages, long unread,
                              List<StoredNotification> items) {
    }

    private final NotificationHistoryRepository repository;
    private final Clock clock;

    public NotificationHistoryService(NotificationHistoryRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    public HistoryPage list(UUID userId, int page, int size, boolean unreadOnly) {
        if (page < 0) {
            throw new InvalidNotificationQueryException("page deve ser maior ou igual a zero");
        }
        if (size < 1 || size > MAX_SIZE) {
            throw new InvalidNotificationQueryException("size deve estar entre 1 e " + MAX_SIZE);
        }
        long total = repository.count(userId, unreadOnly);
        long unread = unreadOnly ? total : repository.count(userId, true);
        int totalPages = (int) ((total + size - 1) / size);
        return new HistoryPage(page, size, total, totalPages, unread,
                repository.page(userId, unreadOnly, page, size));
    }

    public void markRead(UUID userId, UUID notificationId) {
        if (!repository.markRead(notificationId, userId, clock.instant())) {
            throw new NotificationNotFoundException();
        }
    }

    public void markAllRead(UUID userId) {
        repository.markAllRead(userId, clock.instant());
    }
}
