package ElFabrica.Wallet_pay.transaction.service;

import ElFabrica.Wallet_pay.transaction.domain.OperationOrigin;
import java.util.UUID;

/** {@code origin} defaults to the user; only internal callers (the automation engine) pass another one. */
public record TransferCommand(
        UUID senderUserId,
        UUID receiverUserId,
        String amount,
        String description,
        String idempotencyKey,
        OperationOrigin origin
) {

    public TransferCommand {
        if (origin == null) {
            origin = OperationOrigin.user();
        }
    }

    public TransferCommand(UUID senderUserId, UUID receiverUserId, String amount, String description,
                           String idempotencyKey) {
        this(senderUserId, receiverUserId, amount, description, idempotencyKey, OperationOrigin.user());
    }
}
