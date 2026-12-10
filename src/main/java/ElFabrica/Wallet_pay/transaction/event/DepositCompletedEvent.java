package ElFabrica.Wallet_pay.transaction.event;

import ElFabrica.Wallet_pay.common.event.DomainEvent;
import ElFabrica.Wallet_pay.common.money.Money;
import ElFabrica.Wallet_pay.transaction.domain.InitiatedBy;
import ElFabrica.Wallet_pay.transaction.domain.TransactionEntity;
import ElFabrica.Wallet_pay.wallet.domain.WalletEntity;
import java.time.Instant;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;

/** A deposit was credited. Aggregate = the deposit transaction. */
public final class DepositCompletedEvent {

    public static final String TYPE = "DepositCompleted";

    /** {@code balanceAfter} is the wallet balance right after this deposit (a snapshot, not the current balance). */
    public record DepositCompletedPayload(
            UUID transactionId,
            UUID userId,
            UUID walletId,
            String amount,
            String currency,
            String balanceAfter,
            InitiatedBy initiatedBy,
            UUID automationRuleId
    ) {
    }

    private DepositCompletedEvent() {
    }

    public static DomainEvent of(TransactionEntity transaction, UUID userId, WalletEntity wallet, JsonMapper mapper,
                                 Instant occurredAt) {
        DepositCompletedPayload payload = new DepositCompletedPayload(
                transaction.getId(),
                userId,
                wallet.getId(),
                Money.format(transaction.getAmount()),
                transaction.getCurrency(),
                Money.format(wallet.getBalance()),
                transaction.getOrigin().initiatedBy(),
                transaction.getOrigin().automationRuleId()
        );
        return new DomainEvent(
                UUID.randomUUID(), TYPE, occurredAt, transaction.getId(), null, mapper.valueToTree(payload));
    }
}
