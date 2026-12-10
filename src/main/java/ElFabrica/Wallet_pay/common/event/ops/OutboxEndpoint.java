package ElFabrica.Wallet_pay.common.event.ops;

import ElFabrica.Wallet_pay.common.event.OutboxMaintenance;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;
import org.springframework.boot.actuate.endpoint.annotation.Selector;
import org.springframework.boot.actuate.endpoint.annotation.WriteOperation;
import org.springframework.boot.actuate.endpoint.web.WebEndpointResponse;
import org.springframework.stereotype.Component;

/**
 * {@code GET /actuator/outbox[?limit=n]}: counts and parked rows. {@code POST /actuator/outbox/{id}}: requeue a parked
 * row. Served only on the management port (see ActuatorSecurityConfig).
 */
@Component
@Endpoint(id = "outbox")
public class OutboxEndpoint {

    static final int DEFAULT_LIMIT = 50;
    static final int MAX_LIMIT = 500;

    private final OutboxMaintenance outbox;

    public OutboxEndpoint(OutboxMaintenance outbox) {
        this.outbox = outbox;
    }

    public record OutboxReport(long pending, long parked, long oldestPendingAgeSeconds,
                               List<OutboxMaintenance.ParkedEvent> parkedEvents) {
    }

    @ReadOperation
    public OutboxReport report(@Nullable Integer limit) {
        OutboxMaintenance.Summary summary = outbox.summary();
        return new OutboxReport(summary.pending(), summary.parked(), summary.oldestPendingAge().toSeconds(),
                outbox.parked(clamp(limit)));
    }

    @WriteOperation
    public WebEndpointResponse<Map<String, Object>> requeue(@Selector UUID id) {
        if (!outbox.requeue(id)) {
            return new WebEndpointResponse<>(Map.of("id", id, "requeued", false, "reason", "not a parked event"),
                    WebEndpointResponse.STATUS_NOT_FOUND);
        }
        return new WebEndpointResponse<>(Map.of("id", id, "requeued", true));
    }

    static int clamp(@Nullable Integer limit) {
        if (limit == null || limit < 1) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }
}
