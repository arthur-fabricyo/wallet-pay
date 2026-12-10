package ElFabrica.Wallet_pay.notification.service;

import ElFabrica.Wallet_pay.common.event.DomainEvent;
import ElFabrica.Wallet_pay.common.event.EventHandler;
import ElFabrica.Wallet_pay.notification.Notification;
import ElFabrica.Wallet_pay.transaction.event.TransferCompletedEvent;
import ElFabrica.Wallet_pay.transaction.event.TransferCompletedEvent.TransferCompletedPayload;
import ElFabrica.Wallet_pay.user.repository.UserRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Turns a TransferCompleted event into one notification for the sender and one for the receiver. */
@Component
public class TransferCompletedHandler implements EventHandler {

    private static final Logger log = LoggerFactory.getLogger(TransferCompletedHandler.class);

    private final UserRepository userRepository;
    private final NotificationDispatcher dispatcher;
    private final JsonMapper jsonMapper;

    public TransferCompletedHandler(
            UserRepository userRepository,
            NotificationDispatcher dispatcher,
            JsonMapper jsonMapper
    ) {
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
        return TransferCompletedEvent.TYPE;
    }

    @Override
    public void handle(DomainEvent event) {
        TransferCompletedPayload payload = jsonMapper.treeToValue(event.payload(), TransferCompletedPayload.class);
        Optional<String> senderName = nameOf(payload.senderUserId());
        Optional<String> receiverName = nameOf(payload.receiverUserId());

        String amount = NotificationText.brl(payload.amount());
        String when = NotificationText.dateTime(event.occurredAt());

        // A missing user only drops their own notification; the other side is still told, with a neutral name.
        List<Notification> notifications = new ArrayList<>();
        if (senderName.isPresent()) {
            notifications.add(new Notification(
                    event.eventId(),
                    payload.senderUserId(),
                    Notification.TRANSFER_SENT,
                    "Transferência enviada",
                    "Você enviou " + amount + " para " + receiverName.orElse(NotificationText.UNKNOWN_USER)
                            + " em " + when + "."
            ));
        }
        if (receiverName.isPresent()) {
            notifications.add(new Notification(
                    event.eventId(),
                    payload.receiverUserId(),
                    Notification.TRANSFER_RECEIVED,
                    "Transferência recebida",
                    "Você recebeu " + amount + " de " + senderName.orElse(NotificationText.UNKNOWN_USER)
                            + " em " + when + "."
            ));
        }
        if (notifications.size() < 2) {
            log.warn("Event {}: transfer {} references an unknown user; notifying only the known side",
                    event.eventId(), payload.transactionId());
        }

        // Each person is notified independently: a failure for one must not stop the other.
        RuntimeException failure = null;
        for (Notification notification : notifications) {
            try {
                dispatcher.dispatch(notification);
            } catch (RuntimeException e) {
                if (failure == null) {
                    failure = e;
                } else {
                    failure.addSuppressed(e);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    private Optional<String> nameOf(UUID userId) {
        return userRepository.findById(userId).map(user -> NotificationText.displayName(user.getName()));
    }
}
