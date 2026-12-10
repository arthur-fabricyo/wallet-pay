package ElFabrica.Wallet_pay.common.worker;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Background workers. Each group runs on its own threads, so a slow job in one group never delays another.
 *
 * @param outbox          workers publishing the outbox; they run in parallel (rows are claimed with skip locked)
 * @param maintenance     workers for periodic upkeep: monitor and cleanups
 * @param shutdownTimeout how long shutdown waits for running jobs to finish
 */
@Validated
@ConfigurationProperties(prefix = "walletpay.workers")
public record WorkersProperties(
        @NotNull @Valid @DefaultValue Group outbox,
        @NotNull @Valid @DefaultValue Group maintenance,
        @NotNull @DefaultValue("PT30S") Duration shutdownTimeout
) {

    public record Group(@Min(1) @DefaultValue("1") int threads) {
    }
}
