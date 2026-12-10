package ElFabrica.Wallet_pay.common.event;

import ElFabrica.Wallet_pay.common.worker.WorkersConfig;
import ElFabrica.Wallet_pay.common.worker.WorkersProperties;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ScheduledFuture;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;

/**
 * Starts {@code walletpay.workers.outbox.threads} workers, each running {@link OutboxPublisherJob#publishPending()}
 * with {@code walletpay.events.outbox.poll-delay} between its runs. Workers run in parallel on their own threads:
 * claiming with skip locked gives each worker a different set of rows, so nothing is published twice.
 */
@Component
public class OutboxWorkers implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(OutboxWorkers.class);

    private final OutboxPublisherJob job;
    private final TaskScheduler scheduler;
    private final OutboxProperties outboxProperties;
    private final int workers;
    private final List<ScheduledFuture<?>> running = new ArrayList<>();

    public OutboxWorkers(OutboxPublisherJob job, @Qualifier(WorkersConfig.OUTBOX) TaskScheduler scheduler,
                         OutboxProperties outboxProperties, WorkersProperties workersProperties) {
        this.job = job;
        this.scheduler = scheduler;
        this.outboxProperties = outboxProperties;
        this.workers = workersProperties.outbox().threads();
    }

    @Override
    public synchronized void start() {
        for (int i = 0; i < workers; i++) {
            running.add(scheduler.scheduleWithFixedDelay(job::publishPending, outboxProperties.pollDelay()));
        }
        log.info("Started {} outbox worker(s), poll delay {}", workers, outboxProperties.pollDelay());
    }

    /** Stops scheduling new runs; a run in progress finishes (the scheduler waits for it on shutdown). */
    @Override
    public synchronized void stop() {
        running.forEach(future -> future.cancel(false));
        running.clear();
    }

    @Override
    public synchronized boolean isRunning() {
        return !running.isEmpty();
    }

    public int workers() {
        return workers;
    }
}
