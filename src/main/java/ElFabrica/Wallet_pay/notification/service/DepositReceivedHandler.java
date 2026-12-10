package ElFabrica.Wallet_pay.notification.service;

import ElFabrica.Wallet_pay.common.event.DomainEvent;
import ElFabrica.Wallet_pay.common.event.EventHandler;
import ElFabrica.Wallet_pay.notification.Notification;
import ElFabrica.Wallet_pay.transaction.event.MoneyReceivedEvent;
import ElFabrica.Wallet_pay.transaction.event.MoneyReceivedEvent.MoneyReceivedPayload;
import ElFabrica.Wallet_pay.user.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tells the user a deposit was credited. Listens to {@code MoneyReceived} but only acts on {@code source = DEPOSIT}:
 * the receiver of a transfer is already notified from {@code TransferCompleted}, and acting on both would notify twice.
 * The balance stays out of the message: a push is read on the lock screen.
 */
@Component
public class DepositReceivedHandler implements EventHandler {

    private static final Logger log = LoggerFactory.getLogger(DepositReceivedHandler.class);

    private final UserRepository userRepository;
    private final NotificationDispatcher dispatcher;
    private final JsonMapper jsonMapper;

    public DepositReceivedHandler(UserRepository userRepository, NotificationDispatcher dispatcher,
                                  JsonMapper jsonMapper) {
        this.userRepository = userRepository;
        this.dispatcher = dispatcher;
        this.jsonMapper = jsonMapper;
    }

    @Override
    public String consumerName() {
        return "notifications";
    }

    @Override
    public String eventType() {
        return MoneyReceivedEvent.TYPE;
    }

    @Override
    public void handle(DomainEvent event) {
        MoneyReceivedPayload payload = jsonMapper.treeToValue(event.payload(), MoneyReceivedPayload.class);
        if (payload.source() != MoneyReceivedEvent.Source.DEPOSIT) {
            return;
        }
        if (!userRepository.existsById(payload.receiverUserId())) {
            log.warn("Dropping event {}: deposit {} references an unknown user", event.eventId(),
                    payload.transactionId());
            return;
        }

        dispatcher.dispatch(new Notification(
                event.eventId(),
                payload.receiverUserId(),
                Notification.DEPOSIT_COMPLETED,
                "Depósito confirmado",
                "Seu depósito de " + NotificationText.brl(payload.amount()) + " foi creditado em "
                        + NotificationText.dateTime(event.occurredAt()) + "."
        ));
    }
}
