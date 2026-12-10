package ElFabrica.Wallet_pay.common.worker;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * One scheduler per worker group, with named threads ({@code outbox-worker-N}, {@code maintenance-worker-N}).
 * {@code @Scheduled} methods pick their group with {@code scheduler = WorkersConfig.MAINTENANCE}; the maintenance
 * scheduler is also the default ({@code taskScheduler}) for any job that names none.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableConfigurationProperties(WorkersProperties.class)
public class WorkersConfig {

    public static final String OUTBOX = "outboxWorkerScheduler";
    public static final String MAINTENANCE = "taskScheduler";

    private static final Logger log = LoggerFactory.getLogger(WorkersConfig.class);

    @Bean(OUTBOX)
    ThreadPoolTaskScheduler outboxWorkerScheduler(WorkersProperties properties) {
        return scheduler("outbox-worker-", properties.outbox().threads(), properties);
    }

    @Bean(MAINTENANCE)
    @Primary
    ThreadPoolTaskScheduler maintenanceWorkerScheduler(WorkersProperties properties) {
        return scheduler("maintenance-worker-", properties.maintenance().threads(), properties);
    }

    private static ThreadPoolTaskScheduler scheduler(String prefix, int threads, WorkersProperties properties) {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(threads);
        scheduler.setThreadNamePrefix(prefix);
        scheduler.setWaitForTasksToCompleteOnShutdown(true);
        scheduler.setAwaitTerminationMillis(properties.shutdownTimeout().toMillis());
        // Keep repeating after a failure; the job logs its own details, this is the last resort.
        scheduler.setErrorHandler(error -> log.error("Background job failed on {}", Thread.currentThread().getName(),
                error));
        return scheduler;
    }
}
