package ElFabrica.Wallet_pay.transaction.event;

import ElFabrica.Wallet_pay.common.event.DomainEvent;
import ElFabrica.Wallet_pay.common.money.Money;
import ElFabrica.Wallet_pay.transaction.domain.InitiatedBy;
import ElFabrica.Wallet_pay.transaction.domain.TransactionEntity;
import ElFabrica.Wallet_pay.wallet.domain.WalletEntity;
import java.time.Instant;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;

/**
 * Money entered a wallet, whatever the source: the single trigger for "when money comes in". Emitted next to the
 * source-specific event ({@code DepositCompleted}, {@code TransferCompleted}) in the same transaction. Aggregate = the
 * transaction that brought the money.
 */
public final class MoneyReceivedEvent {

    public static final String TYPE = "MoneyReceived";

    public enum Source {
        DEPOSIT,
        TRANSFER
    }

    /**
     * @param senderUserId null for a deposit
     * @param balanceAfter the receiving wallet's balance right after this credit (a snapshot)
     * @param initiatedBy  who started the operation that brought the money; an automation must not react to money its
     *                     own kind moved without a loop guard
     */
    public record MoneyReceivedPayload(
            UUID transactionId,
            Source source,
            UUID receiverUserId,
            UUID receiverWalletId,
            UUID senderUserId,
            String amount,
            String currency,
            String balanceAfter,
            InitiatedBy initiatedBy,
            UUID automationRuleId
    ) {
    }

    private MoneyReceivedEvent() {
    }

    public static DomainEvent fromDeposit(TransactionEntity transaction, UUID userId, WalletEntity wallet,
                                          JsonMapper mapper, Instant occurredAt) {
        return of(transaction, Source.DEPOSIT, userId, wallet, null, mapper, occurredAt);
    }

    public static DomainEvent fromTransfer(TransactionEntity transaction, UUID receiverUserId,
                                           WalletEntity receiverWallet, UUID senderUserId, JsonMapper mapper,
                                           Instant occurredAt) {
        return of(transaction, Source.TRANSFER, receiverUserId, receiverWallet, senderUserId, mapper, occurredAt);
    }

    private static DomainEvent of(TransactionEntity transaction, Source source, UUID receiverUserId,
                                  WalletEntity receiverWallet, UUID senderUserId, JsonMapper mapper,
                                  Instant occurredAt) {
        MoneyReceivedPayload payload = new MoneyReceivedPayload(
                transaction.getId(),
                source,
                receiverUserId,
                receiverWallet.getId(),
                senderUserId,
                Money.format(transaction.getAmount()),
                transaction.getCurrency(),
                Money.format(receiverWallet.getBalance()),
                transaction.getOrigin().initiatedBy(),
                transaction.getOrigin().automationRuleId()
        );
        return new DomainEvent(
                UUID.randomUUID(), TYPE, occurredAt, transaction.getId(), null, mapper.valueToTree(payload));
    }
}
