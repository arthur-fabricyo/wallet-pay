package ElFabrica.Wallet_pay.common.event;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Outbox publishing settings.
 *
 * @param pollDelay      pause between two runs of the publisher job
 * @param batchSize      rows claimed per run
 * @param maxAttempts    failed publish attempts before a row is parked
 * @param initialBackoff wait after the first failure; doubles on each further failure
 * @param maxBackoff     ceiling for the wait between attempts
 * @param lease          how long a claimed row stays reserved for the instance publishing it
 */
@Validated
@ConfigurationProperties(prefix = "walletpay.events.outbox")
public record OutboxProperties(
        @NotNull @DefaultValue("PT2S") Duration pollDelay,
        @Min(1) @DefaultValue("100") int batchSize,
        @Min(1) @DefaultValue("5") int maxAttempts,
        @NotNull @DefaultValue("PT5S") Duration initialBackoff,
        @NotNull @DefaultValue("PT5M") Duration maxBackoff,
        @NotNull @DefaultValue("PT1M") Duration lease
) {

    /** Wait before the next attempt after {@code attempts} failures (1-based): initial * 2^(attempts-1), capped. */
    public Duration backoffAfter(int attempts) {
        int exponent = Math.min(Math.max(attempts - 1, 0), 30);
        Duration backoff = initialBackoff.multipliedBy(1L << exponent);
        return backoff.compareTo(maxBackoff) > 0 ? maxBackoff : backoff;
    }
}
