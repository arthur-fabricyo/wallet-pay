package ElFabrica.Wallet_pay.notification.dto;

import ElFabrica.Wallet_pay.notification.NotificationChannelType;
import ElFabrica.Wallet_pay.notification.NotificationFrequency;

public record NotificationPreferenceResponseDTO(NotificationChannelType channel, boolean enabled,
                                                NotificationFrequency frequency) {
}
