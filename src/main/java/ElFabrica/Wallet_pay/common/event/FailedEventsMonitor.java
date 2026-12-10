package ElFabrica.Wallet_pay.common.event;

import ElFabrica.Wallet_pay.common.worker.WorkersConfig;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodically counts events that need a person: parked outbox rows and dead-lettered messages. Publishes the counts
 * as gauges ({@code walletpay.outbox.parked}, {@code walletpay.outbox.pending},
 * {@code walletpay.outbox.oldest.pending.age}, {@code walletpay.events.dead.letters} per queue) and logs a WARN when a
 * count grows, so an alert can key on either.
 */
@Component
public class FailedEventsMonitor {

    private static final Logger log = LoggerFactory.getLogger(FailedEventsMonitor.class);

    private final OutboxMaintenance outbox;
    private final DeadLetters deadLetters;
    private final MeterRegistry meterRegistry;

    private final AtomicLong pending = new AtomicLong();
    private final AtomicLong parked = new AtomicLong();
    private final AtomicLong oldestPendingSeconds = new AtomicLong();
    private final Map<String, AtomicLong> deadLetterCounts = new ConcurrentHashMap<>();

    public FailedEventsMonitor(OutboxMaintenance outbox, DeadLetters deadLetters, MeterRegistry meterRegistry) {
        this.outbox = outbox;
        this.deadLetters = deadLetters;
        this.meterRegistry = meterRegistry;
        Gauge.builder("walletpay.outbox.pending", pending, AtomicLong::get)
                .description("Outbox rows waiting to be published").register(meterRegistry);
        Gauge.builder("walletpay.outbox.parked", parked, AtomicLong::get)
                .description("Outbox rows given up on (need manual requeue)").register(meterRegistry);
        Gauge.builder("walletpay.outbox.oldest.pending.age", oldestPendingSeconds, AtomicLong::get)
                .baseUnit("seconds").description("Age of the oldest outbox row still waiting").register(meterRegistry);
    }

    @Scheduled(fixedDelayString = "${walletpay.events.monitor.interval:PT1M}",
            initialDelayString = "${walletpay.events.monitor.interval:PT1M}", scheduler = WorkersConfig.MAINTENANCE)
    public void scheduledCheck() {
        check();
    }

    /** Refreshes the gauges and warns about growth. Each source is checked on its own so one outage does not hide the other. */
    public void check() {
        try {
            OutboxMaintenance.Summary summary = outbox.summary();
            pending.set(summary.pending());
            oldestPendingSeconds.set(summary.oldestPendingAge().toSeconds());
            long before = parked.getAndSet(summary.parked());
            if (summary.parked() > before) {
                log.warn("Outbox has {} parked event(s) (was {}); inspect and requeue via /actuator/outbox",
                        summary.parked(), before);
            }
        } catch (RuntimeException e) {
            log.warn("Could not read outbox counts: {}", e.toString());
        }

        try {
            for (DeadLetters.QueueInfo queue : deadLetters.queues()) {
                AtomicLong count = deadLetterCounts.computeIfAbsent(queue.name(), this::registerDeadLetterGauge);
                long before = count.getAndSet(queue.messages());
                if (queue.messages() > before) {
                    log.warn("Dead-letter queue {} has {} message(s) (was {}); inspect and replay via "
                            + "/actuator/deadletters", queue.name(), queue.messages(), before);
                }
            }
        } catch (RuntimeException e) {
            log.warn("Could not read dead-letter queues: {}", e.toString());
        }
    }

    private AtomicLong registerDeadLetterGauge(String queue) {
        AtomicLong count = new AtomicLong();
        Gauge.builder("walletpay.events.dead.letters", count, AtomicLong::get)
                .tag("queue", queue)
                .description("Messages in the dead-letter queue")
                .register(meterRegistry);
        return count;
    }
}
