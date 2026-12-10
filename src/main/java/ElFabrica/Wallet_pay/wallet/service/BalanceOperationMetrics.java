package ElFabrica.Wallet_pay.wallet.service;

import ElFabrica.Wallet_pay.common.error.BusinessException;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.function.Supplier;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Component;

/**
 * Metrics for balance operations (the outer retry layer around the inner transaction):
 *
 * <ul>
 *   <li>{@code walletpay.balance.transaction{operation, outcome}} — duration of each inner transaction attempt,
 *       commit included; outcome = {@code success}, {@code rejected} (business rule), {@code conflict} (optimistic
 *       lock, will be retried) or {@code error}</li>
 *   <li>{@code walletpay.balance.attempts{operation}} — attempts per operation (1 = no retry)</li>
 *   <li>{@code walletpay.balance.conflicts.exhausted{operation}} — operations that gave up after all retries</li>
 * </ul>
 *
 * The inner transaction holds row locks and grows with every check added to it (limits, idempotency, audit, outbox),
 * so its duration is the number to watch as the automation engine starts calling it.
 */
@Component
public class BalanceOperationMetrics {

    public static final String TRANSFER = "transfer";
    public static final String DEPOSIT = "deposit";

    private final MeterRegistry registry;

    public BalanceOperationMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    /** Counts attempts of one operation and times each of them. */
    public Attempts start(String operation) {
        return new Attempts(operation);
    }

    public void conflictsExhausted(String operation) {
        Counter.builder("walletpay.balance.conflicts.exhausted").tag("operation", operation)
                .description("Balance operations that gave up after all optimistic-lock retries")
                .register(registry).increment();
    }

    public final class Attempts {
        private final String operation;
        private int count;

        private Attempts(String operation) {
            this.operation = operation;
        }

        /** Runs one attempt of the inner transaction, timing it by outcome. */
        public <T> T attempt(Supplier<T> innerTransaction) {
            count++;
            Timer.Sample sample = Timer.start(registry);
            String outcome = "error";
            try {
                T result = innerTransaction.get();
                outcome = "success";
                return result;
            } catch (OptimisticLockingFailureException e) {
                outcome = "conflict";
                throw e;
            } catch (BusinessException e) {
                outcome = "rejected";
                throw e;
            } finally {
                sample.stop(Timer.builder("walletpay.balance.transaction")
                        .tag("operation", operation).tag("outcome", outcome)
                        .description("Inner balance transaction attempt, commit included")
                        .publishPercentileHistogram()
                        .register(registry));
            }
        }

        /** Records how many attempts the operation took; call once when it is over, whatever the result. */
        public void finish() {
            DistributionSummary.builder("walletpay.balance.attempts").tag("operation", operation)
                    .description("Inner transaction attempts per balance operation")
                    .register(registry).record(count);
        }
    }
}
