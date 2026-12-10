package ElFabrica.Wallet_pay.transaction.service;

import ElFabrica.Wallet_pay.audit.AuditAction;
import ElFabrica.Wallet_pay.audit.AuditEntry;
import ElFabrica.Wallet_pay.audit.AuditLogger;
import ElFabrica.Wallet_pay.common.error.BusinessException;
import ElFabrica.Wallet_pay.common.idempotency.IdempotentResult;
import ElFabrica.Wallet_pay.wallet.service.BalanceConflictException;
import ElFabrica.Wallet_pay.wallet.service.BalanceOperationMetrics;
import ElFabrica.Wallet_pay.wallet.service.LimitExceededException;
import java.util.Map;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;

@Service
public class TransferService {

    private final RetryTemplate balanceRetryTemplate;
    private final CreateTransferUseCase createTransferUseCase;
    private final AuditLogger auditLogger;
    private final BalanceOperationMetrics metrics;

    public TransferService(
            RetryTemplate balanceRetryTemplate,
            CreateTransferUseCase createTransferUseCase,
            AuditLogger auditLogger,
            BalanceOperationMetrics metrics
    ) {
        this.balanceRetryTemplate = balanceRetryTemplate;
        this.createTransferUseCase = createTransferUseCase;
        this.auditLogger = auditLogger;
        this.metrics = metrics;
    }

    public IdempotentResult<TransferResult> transfer(TransferCommand command) {
        try {
            return transferWithRetry(command);
        } catch (BusinessException exception) {
            auditLogger.recordFailure(command.attributeTo(AuditEntry.failure(
                    AuditAction.TRANSFER_REJECTED,
                    null,
                    exception.getErrorCode(),
                    rejectionMetadata(command, exception)
            )));
            throw exception;
        }
    }

    private IdempotentResult<TransferResult> transferWithRetry(TransferCommand command) {
        BalanceOperationMetrics.Attempts attempts = metrics.start(BalanceOperationMetrics.TRANSFER);
        try {
            return balanceRetryTemplate.invoke(() -> attempts.attempt(() -> createTransferUseCase.transfer(command)));
        } catch (OptimisticLockingFailureException exception) {
            metrics.conflictsExhausted(BalanceOperationMetrics.TRANSFER);
            throw new BalanceConflictException("Operacao concorrente na carteira, tente novamente");
        } finally {
            attempts.finish();
        }
    }

    private static Map<String, String> rejectionMetadata(TransferCommand command, BusinessException exception) {
        return AuditEntry.metadata(
                "amount", AuditEntry.truncateRaw(command.amount()),
                "receiverUserId", command.receiverUserId(),
                "failureCode", exception.getErrorCode(),
                "limitType", exception instanceof LimitExceededException limitExceeded ? limitExceeded.getLimitType() : null
        );
    }
}
