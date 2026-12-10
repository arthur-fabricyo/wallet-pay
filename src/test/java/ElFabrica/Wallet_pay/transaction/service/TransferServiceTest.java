package ElFabrica.Wallet_pay.transaction.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ElFabrica.Wallet_pay.audit.AuditAction;
import ElFabrica.Wallet_pay.common.error.ErrorCode;
import ElFabrica.Wallet_pay.common.idempotency.IdempotentResult;
import ElFabrica.Wallet_pay.config.ResilienceConfig;
import ElFabrica.Wallet_pay.support.RecordingAuditLogger;
import ElFabrica.Wallet_pay.transaction.domain.TransactionStatus;
import ElFabrica.Wallet_pay.transaction.domain.TransactionType;
import ElFabrica.Wallet_pay.wallet.service.BalanceConflictException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;

class TransferServiceTest {

    private static final TransferCommand COMMAND = new TransferCommand(
            UUID.randomUUID(),
            UUID.randomUUID(),
            "10.00",
            null,
            "chave-1"
    );

    @Test
    void shouldAuditTheRejectionOnceAfterTheLastAttempt() {
        RecordingAuditLogger auditLogger = new RecordingAuditLogger();
        FakeCreateTransferUseCase useCase = new FakeCreateTransferUseCase(Integer.MAX_VALUE);
        TransferService service = new TransferService(new ResilienceConfig().balanceRetryTemplate(), useCase, auditLogger, new ElFabrica.Wallet_pay.wallet.service.BalanceOperationMetrics(new io.micrometer.core.instrument.simple.SimpleMeterRegistry()));

        assertThatThrownBy(() -> service.transfer(COMMAND)).isInstanceOf(BalanceConflictException.class);

        assertThat(useCase.calls).isEqualTo(4);
        assertThat(auditLogger.failures).singleElement().satisfies(entry -> {
            assertThat(entry.action()).isEqualTo(AuditAction.TRANSFER_REJECTED);
            assertThat(entry.failureCode()).isEqualTo(ErrorCode.BALANCE_CONFLICT);
            assertThat(entry.actorUserId()).isEqualTo(COMMAND.senderUserId());
            assertThat(entry.metadata())
                    .containsEntry("amount", "10.00")
                    .containsEntry("receiverUserId", COMMAND.receiverUserId().toString())
                    .containsEntry("failureCode", "BALANCE_CONFLICT");
        });
    }

    @Test
    void shouldRetryOptimisticLockingFailuresUntilSuccess() {
        FakeCreateTransferUseCase useCase = new FakeCreateTransferUseCase(2);
        TransferService service = new TransferService(new ResilienceConfig().balanceRetryTemplate(), useCase, new RecordingAuditLogger(), new ElFabrica.Wallet_pay.wallet.service.BalanceOperationMetrics(new io.micrometer.core.instrument.simple.SimpleMeterRegistry()));

        IdempotentResult<TransferResult> outcome = service.transfer(COMMAND);

        assertThat(outcome.result()).isSameAs(useCase.result);
        assertThat(useCase.calls).isEqualTo(3);
    }

    @Test
    void shouldGiveUpAfterFourCallsWithBalanceConflict() {
        FakeCreateTransferUseCase useCase = new FakeCreateTransferUseCase(Integer.MAX_VALUE);
        TransferService service = new TransferService(new ResilienceConfig().balanceRetryTemplate(), useCase, new RecordingAuditLogger(), new ElFabrica.Wallet_pay.wallet.service.BalanceOperationMetrics(new io.micrometer.core.instrument.simple.SimpleMeterRegistry()));

        assertThatThrownBy(() -> service.transfer(COMMAND))
                .isInstanceOf(BalanceConflictException.class)
                .hasMessage("Operacao concorrente na carteira, tente novamente");
        assertThat(useCase.calls).isEqualTo(4);
    }

    @Test
    void shouldNotRetryBusinessErrors() {
        FakeCreateTransferUseCase useCase = new FakeCreateTransferUseCase(0);
        useCase.businessError = new InsufficientBalanceException("Saldo insuficiente");
        TransferService service = new TransferService(new ResilienceConfig().balanceRetryTemplate(), useCase, new RecordingAuditLogger(), new ElFabrica.Wallet_pay.wallet.service.BalanceOperationMetrics(new io.micrometer.core.instrument.simple.SimpleMeterRegistry()));

        assertThatThrownBy(() -> service.transfer(COMMAND))
                .isInstanceOf(InsufficientBalanceException.class);
        assertThat(useCase.calls).isEqualTo(1);
    }

    @Test
    void shouldMeasureEachAttemptByOutcomeAndCountAttempts() {
        io.micrometer.core.instrument.simple.SimpleMeterRegistry registry =
                new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
        FakeCreateTransferUseCase useCase = new FakeCreateTransferUseCase(2);
        TransferService service = new TransferService(new ResilienceConfig().balanceRetryTemplate(), useCase,
                new RecordingAuditLogger(), new ElFabrica.Wallet_pay.wallet.service.BalanceOperationMetrics(registry));

        service.transfer(COMMAND);

        assertThat(registry.get("walletpay.balance.transaction")
                .tags("operation", "transfer", "outcome", "conflict").timer().count()).isEqualTo(2);
        assertThat(registry.get("walletpay.balance.transaction")
                .tags("operation", "transfer", "outcome", "success").timer().count()).isEqualTo(1);
        assertThat(registry.get("walletpay.balance.attempts").tags("operation", "transfer").summary().max())
                .isEqualTo(3);
        assertThat(registry.find("walletpay.balance.conflicts.exhausted").counter()).isNull();
    }

    @Test
    void shouldCountExhaustedConflictsAndRejections() {
        io.micrometer.core.instrument.simple.SimpleMeterRegistry registry =
                new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
        ElFabrica.Wallet_pay.wallet.service.BalanceOperationMetrics metrics =
                new ElFabrica.Wallet_pay.wallet.service.BalanceOperationMetrics(registry);
        TransferService conflicting = new TransferService(new ResilienceConfig().balanceRetryTemplate(),
                new FakeCreateTransferUseCase(Integer.MAX_VALUE), new RecordingAuditLogger(), metrics);
        FakeCreateTransferUseCase rejectingUseCase = new FakeCreateTransferUseCase(0);
        rejectingUseCase.businessError = new InsufficientBalanceException("Saldo insuficiente");
        TransferService rejecting = new TransferService(new ResilienceConfig().balanceRetryTemplate(),
                rejectingUseCase, new RecordingAuditLogger(), metrics);

        assertThatThrownBy(() -> conflicting.transfer(COMMAND)).isInstanceOf(BalanceConflictException.class);
        assertThatThrownBy(() -> rejecting.transfer(COMMAND)).isInstanceOf(InsufficientBalanceException.class);

        assertThat(registry.get("walletpay.balance.conflicts.exhausted").tags("operation", "transfer")
                .counter().count()).isEqualTo(1);
        assertThat(registry.get("walletpay.balance.transaction")
                .tags("operation", "transfer", "outcome", "rejected").timer().count()).isEqualTo(1);
        assertThat(registry.get("walletpay.balance.attempts").tags("operation", "transfer").summary().count())
                .isEqualTo(2);
    }

    static class FakeCreateTransferUseCase extends CreateTransferUseCase {

        private final int failuresBeforeSuccess;
        private final TransferResult result = new TransferResult(
                UUID.randomUUID(),
                TransactionType.TRANSFER,
                TransactionStatus.COMPLETED,
                "10.00",
                "BRL",
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                Instant.now(),
                Instant.now()
        );
        private RuntimeException businessError;
        private int calls;

        FakeCreateTransferUseCase(int failuresBeforeSuccess) {
            super(null, null, null, null, null, null, null, null);
            this.failuresBeforeSuccess = failuresBeforeSuccess;
        }

        @Override
        public IdempotentResult<TransferResult> transfer(TransferCommand command) {
            calls++;
            if (businessError != null) {
                throw businessError;
            }
            if (calls <= failuresBeforeSuccess) {
                throw new OptimisticLockingFailureException("versao da carteira mudou");
            }
            return new IdempotentResult<>(result, false);
        }
    }
}
