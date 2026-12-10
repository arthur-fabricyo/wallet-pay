package ElFabrica.Wallet_pay.notification.dto;

import ElFabrica.Wallet_pay.notification.NotificationFrequency;
import jakarta.validation.constraints.NotNull;

/** {@code frequency} is optional: absent keeps the current one. */
public record UpdateNotificationPreferenceRequestDTO(
        @NotNull(message = "enabled e obrigatorio")
        Boolean enabled,

        NotificationFrequency frequency
) {
}
