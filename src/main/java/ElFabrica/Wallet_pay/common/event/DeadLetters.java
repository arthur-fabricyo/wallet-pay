package ElFabrica.Wallet_pay.common.event;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Port for the broker's dead-letter queues: one per {@link EventHandler}, holding the deliveries that kept failing.
 * Queue names are opaque identifiers chosen by the adapter.
 */
public interface DeadLetters {

    /** One entry per handler, with how many messages its dead-letter queue currently holds. */
    List<QueueInfo> queues();

    /**
     * Up to {@code limit} messages of the queue, oldest first, without removing them. Empty when the queue is not one
     * of the dead-letter queues.
     */
    Optional<List<DeadLetter>> peek(String queue, int limit);

    /**
     * Sends up to {@code limit} messages back to the handler's queue, oldest first, each removed from the dead-letter
     * queue only after the broker accepted it again. Empty when the queue is not one of the dead-letter queues.
     */
    Optional<Integer> replay(String queue, int limit);

    record QueueInfo(String name, String consumer, String eventType, long messages) {
    }

    /** What is known about a dead message; the payload is left out on purpose (it may hold personal data). */
    record DeadLetter(UUID eventId, String eventType, UUID aggregateId, String requestId, Instant occurredAt,
                      String reason, long deaths, boolean readable) {
    }
}
