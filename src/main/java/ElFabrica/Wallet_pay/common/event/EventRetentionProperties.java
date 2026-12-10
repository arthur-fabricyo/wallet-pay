package ElFabrica.Wallet_pay.common.event;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * How long event bookkeeping is kept.
 *
 * @param publishedOutbox        published outbox rows; parked and pending rows are never deleted by age
 * @param notificationDeliveries delivery records used to drop duplicate notifications; a message replayed after this
 *                               window (e.g. from the dead-letter queue) could notify twice, so keep it longer than
 *                               any realistic replay
 */
@Validated
@ConfigurationProperties(prefix = "walletpay.events.retention")
public record EventRetentionProperties(
        @NotNull @DefaultValue("P30D") Duration publishedOutbox,
        @NotNull @DefaultValue("P90D") Duration notificationDeliveries
) {
}
