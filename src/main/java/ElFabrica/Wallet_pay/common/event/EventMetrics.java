package ElFabrica.Wallet_pay.common.event;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import org.springframework.stereotype.Component;

/**
 * Event flow metrics (Micrometer). Tags are low-cardinality on purpose: event type, consumer, outcome, reason — never
 * ids. Gauges for backlog sizes (pending, parked, dead letters) live in {@link FailedEventsMonitor}.
 *
 * <ul>
 *   <li>{@code walletpay.outbox.published{type}} — events accepted by the broker</li>
 *   <li>{@code walletpay.outbox.publish.failures{type}} — failed publish attempts (each retry counts)</li>
 *   <li>{@code walletpay.outbox.parked.events{type, reason=max_attempts|unreadable}} — rows given up on</li>
 *   <li>{@code walletpay.outbox.publish.duration{type, outcome}} — time spent in the broker call</li>
 *   <li>{@code walletpay.outbox.delay{type}} — from the event being recorded to it being published (outbox lag)</li>
 *   <li>{@code walletpay.events.handled{consumer, type, outcome=success|failure|unreadable}} — handler runs (each
 *       delivery attempt counts), with duration</li>
 * </ul>
 */
@Component
public class EventMetrics {

    public enum HandleOutcome {
        SUCCESS,
        FAILURE,
        /** The message could not be read into an event; it goes straight to the dead-letter queue. */
        UNREADABLE
    }

    public enum ParkReason {
        MAX_ATTEMPTS,
        UNREADABLE
    }

    private final MeterRegistry registry;

    public EventMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void published(String type, Duration publishDuration, Duration delaySinceRecorded) {
        Counter.builder("walletpay.outbox.published").tag("type", type)
                .description("Events accepted by the broker").register(registry).increment();
        publishTimer(type, "success").record(publishDuration);
        Timer.builder("walletpay.outbox.delay").tag("type", type)
                .description("Time from the event being recorded to it being published")
                .register(registry).record(nonNegative(delaySinceRecorded));
    }

    public void publishFailed(String type, Duration publishDuration) {
        Counter.builder("walletpay.outbox.publish.failures").tag("type", type)
                .description("Failed publish attempts").register(registry).increment();
        publishTimer(type, "failure").record(publishDuration);
    }

    public void parked(String type, ParkReason reason) {
        Counter.builder("walletpay.outbox.parked.events").tag("type", type)
                .tag("reason", reason.name().toLowerCase())
                .description("Outbox rows given up on").register(registry).increment();
    }

    public void handled(String consumer, String type, HandleOutcome outcome, Duration duration) {
        Timer.builder("walletpay.events.handled")
                .tag("consumer", consumer).tag("type", type).tag("outcome", outcome.name().toLowerCase())
                .description("Event handler runs (each delivery attempt)")
                .register(registry).record(duration);
    }

    private Timer publishTimer(String type, String outcome) {
        return Timer.builder("walletpay.outbox.publish.duration").tag("type", type).tag("outcome", outcome)
                .description("Time spent publishing to the broker").register(registry);
    }

    private static Duration nonNegative(Duration duration) {
        return duration.isNegative() ? Duration.ZERO : duration;
    }
}
