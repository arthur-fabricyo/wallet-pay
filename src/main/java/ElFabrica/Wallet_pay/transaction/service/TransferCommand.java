package ElFabrica.Wallet_pay.transaction.service;

import ElFabrica.Wallet_pay.audit.AuditEntry;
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

    /** Audit actor: the sender, or the automation engine acting on the sender's behalf. */
    public AuditEntry attributeTo(AuditEntry entry) {
        return origin.isAutomation()
                ? entry.bySystem(AUTOMATION_COMPONENT, senderUserId)
                : entry.withActor(senderUserId);
    }

    /** Name of the automation engine in audit records ({@code audit_events.actor_system}). */
    public static final String AUTOMATION_COMPONENT = "automation";
}
