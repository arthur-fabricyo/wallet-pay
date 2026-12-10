package ElFabrica.Wallet_pay.notification.dto;

import java.time.Instant;
import java.util.UUID;

public record NotificationResponseDTO(
        UUID id,
        String kind,
        String title,
        String body,
        Instant createdAt,
        Instant readAt
) {
}
