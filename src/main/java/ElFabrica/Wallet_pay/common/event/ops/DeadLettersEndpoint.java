package ElFabrica.Wallet_pay.common.event.ops;

import ElFabrica.Wallet_pay.common.event.DeadLetters;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;
import org.springframework.boot.actuate.endpoint.annotation.Selector;
import org.springframework.boot.actuate.endpoint.annotation.WriteOperation;
import org.springframework.boot.actuate.endpoint.web.WebEndpointResponse;
import org.springframework.stereotype.Component;

/**
 * {@code GET /actuator/deadletters}: dead-letter queues and their sizes. {@code GET /actuator/deadletters/{queue}}:
 * peek at messages (not removed). {@code POST /actuator/deadletters/{queue}} with optional {@code {"limit": n}}: send
 * messages back to the handler's queue. Served only on the management port (see ActuatorSecurityConfig).
 */
@Component
@Endpoint(id = "deadletters")
public class DeadLettersEndpoint {

    private final DeadLetters deadLetters;

    public DeadLettersEndpoint(DeadLetters deadLetters) {
        this.deadLetters = deadLetters;
    }

    @ReadOperation
    public List<DeadLetters.QueueInfo> queues() {
        return deadLetters.queues();
    }

    @ReadOperation
    public WebEndpointResponse<?> peek(@Selector String queue, @Nullable Integer limit) {
        return deadLetters.peek(queue, OutboxEndpoint.clamp(limit))
                .<WebEndpointResponse<?>>map(WebEndpointResponse::new)
                .orElseGet(() -> notFound(queue));
    }

    @WriteOperation
    public WebEndpointResponse<?> replay(@Selector String queue, @Nullable Integer limit) {
        return deadLetters.replay(queue, OutboxEndpoint.clamp(limit))
                .<WebEndpointResponse<?>>map(count -> new WebEndpointResponse<>(Map.of("queue", queue, "replayed", count)))
                .orElseGet(() -> notFound(queue));
    }

    private static WebEndpointResponse<?> notFound(String queue) {
        return new WebEndpointResponse<>(Map.of("queue", queue, "reason", "not a dead-letter queue"),
                WebEndpointResponse.STATUS_NOT_FOUND);
    }
}
