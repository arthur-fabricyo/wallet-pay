package ElFabrica.Wallet_pay.wallet.service;

import ElFabrica.Wallet_pay.audit.AuditAction;
import ElFabrica.Wallet_pay.audit.AuditEntry;
import ElFabrica.Wallet_pay.audit.AuditLogger;
import ElFabrica.Wallet_pay.common.error.BusinessException;
import ElFabrica.Wallet_pay.common.idempotency.IdempotentResult;
import java.util.Map;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;

@Service
public class DepositService {

    private final RetryTemplate balanceRetryTemplate;
    private final CreateDepositUseCase createDepositUseCase;
    private final AuditLogger auditLogger;
    private final BalanceOperationMetrics metrics;

    public DepositService(
            RetryTemplate balanceRetryTemplate,
            CreateDepositUseCase createDepositUseCase,
            AuditLogger auditLogger,
            BalanceOperationMetrics metrics
    ) {
        this.balanceRetryTemplate = balanceRetryTemplate;
        this.createDepositUseCase = createDepositUseCase;
        this.auditLogger = auditLogger;
        this.metrics = metrics;
    }

    public IdempotentResult<DepositResult> deposit(DepositCommand command) {
        try {
            return depositWithRetry(command);
        } catch (BusinessException exception) {
            auditLogger.recordFailure(AuditEntry.failure(
                    AuditAction.DEPOSIT_REJECTED,
                    null,
                    exception.getErrorCode(),
                    rejectionMetadata(command, exception)
            ).withActor(command.userId()));
            throw exception;
        }
    }

    private IdempotentResult<DepositResult> depositWithRetry(DepositCommand command) {
        BalanceOperationMetrics.Attempts attempts = metrics.start(BalanceOperationMetrics.DEPOSIT);
        try {
            return balanceRetryTemplate.invoke(() -> attempts.attempt(() -> createDepositUseCase.deposit(command)));
        } catch (OptimisticLockingFailureException exception) {
            metrics.conflictsExhausted(BalanceOperationMetrics.DEPOSIT);
            throw new BalanceConflictException("Operacao concorrente na carteira, tente novamente");
        } finally {
            attempts.finish();
        }
    }

    private static Map<String, String> rejectionMetadata(DepositCommand command, BusinessException exception) {
        return AuditEntry.metadata(
                "amount", AuditEntry.truncateRaw(command.amount()),
                "failureCode", exception.getErrorCode(),
                "limitType", exception instanceof LimitExceededException limitExceeded ? limitExceeded.getLimitType() : null
        );
    }
}
