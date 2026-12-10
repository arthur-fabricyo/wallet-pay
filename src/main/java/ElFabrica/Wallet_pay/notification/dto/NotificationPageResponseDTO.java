package ElFabrica.Wallet_pay.notification.dto;

import java.util.List;

public record NotificationPageResponseDTO(
        int page,
        int size,
        long totalElements,
        int totalPages,
        long unread,
        List<NotificationResponseDTO> items
) {
}
