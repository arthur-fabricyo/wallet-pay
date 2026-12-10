package ElFabrica.Wallet_pay.notification.dto;

import ElFabrica.Wallet_pay.notification.NotificationType;

public record NotificationTypePreferenceResponseDTO(NotificationType type, boolean enabled,
                                                    boolean userControllable) {
}
