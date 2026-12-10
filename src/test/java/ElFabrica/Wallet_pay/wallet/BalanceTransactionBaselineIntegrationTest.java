package ElFabrica.Wallet_pay.wallet;

import static org.assertj.core.api.Assertions.assertThat;

import ElFabrica.Wallet_pay.support.AbstractIntegrationTest;
import ElFabrica.Wallet_pay.support.TestUser;
import ElFabrica.Wallet_pay.transaction.service.TransferCommand;
import ElFabrica.Wallet_pay.transaction.service.TransferService;
import ElFabrica.Wallet_pay.wallet.service.DepositCommand;
import ElFabrica.Wallet_pay.wallet.service.DepositService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.distribution.HistogramSnapshot;
import io.micrometer.core.instrument.distribution.ValueAtPercentile;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Runs real deposits and transfers and checks the inner transaction is measured. Also logs a baseline of its duration
 * (local Testcontainers, so only an order of magnitude) under "BALANCE BASELINE".
 */
class BalanceTransactionBaselineIntegrationTest extends AbstractIntegrationTest {

    private static final Logger log = LoggerFactory.getLogger(BalanceTransactionBaselineIntegrationTest.class);
    private static final int OPERATIONS = 40;

    @Autowired
    private DepositService depositService;

    @Autowired
    private TransferService transferService;

    @Autowired
    private MeterRegistry registry;

    @Test
    void depositsAndTransfersAreMeasured() {
        TestUser ana = createVerifiedUser("Ana", "0.00");
        TestUser bruno = createVerifiedUser("Bruno", "0.00");
        long depositsBefore = count("deposit");
        long transfersBefore = count("transfer");

        for (int i = 0; i < OPERATIONS; i++) {
            depositService.deposit(new DepositCommand(ana.userId(), "10.00", null, UUID.randomUUID().toString()));
            transferService.transfer(new TransferCommand(ana.userId(), bruno.userId(), "5.00", null,
                    UUID.randomUUID().toString()));
        }

        assertThat(count("deposit") - depositsBefore).isEqualTo(OPERATIONS);
        assertThat(count("transfer") - transfersBefore).isEqualTo(OPERATIONS);
        logBaseline("deposit");
        logBaseline("transfer");
    }

    private long count(String operation) {
        Timer timer = registry.find("walletpay.balance.transaction")
                .tags("operation", operation, "outcome", "success").timer();
        return timer == null ? 0 : timer.count();
    }

    private void logBaseline(String operation) {
        Timer timer = registry.get("walletpay.balance.transaction")
                .tags("operation", operation, "outcome", "success").timer();
        HistogramSnapshot snapshot = timer.takeSnapshot();
        StringBuilder percentiles = new StringBuilder();
        for (ValueAtPercentile value : snapshot.percentileValues()) {
            percentiles.append(String.format(" p%.0f=%.1fms", value.percentile() * 100,
                    value.value(TimeUnit.MILLISECONDS)));
        }
        log.info("BALANCE BASELINE {}: n={} mean={}ms max={}ms{}", operation, timer.count(),
                String.format("%.1f", timer.mean(TimeUnit.MILLISECONDS)),
                String.format("%.1f", timer.max(TimeUnit.MILLISECONDS)), percentiles);
    }
}
