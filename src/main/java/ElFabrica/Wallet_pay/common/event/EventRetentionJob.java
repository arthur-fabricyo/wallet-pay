package ElFabrica.Wallet_pay.common.event;

import ElFabrica.Wallet_pay.common.worker.SingleInstanceJobLock;
import ElFabrica.Wallet_pay.common.worker.WorkersConfig;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Deletes old event bookkeeping in small batches: published outbox rows and notification delivery records past their
 * retention. Pending and parked outbox rows are kept whatever their age. Runs on the maintenance workers and on one
 * instance at a time.
 */
@Component
@EnableConfigurationProperties(EventRetentionProperties.class)
public class EventRetentionJob {

    static final int BATCH_SIZE = 1000;

    private static final Logger log = LoggerFactory.getLogger(EventRetentionJob.class);

    private final JdbcClient jdbcClient;
    private final Clock clock;
    private final EventRetentionProperties properties;
    private final SingleInstanceJobLock lock;

    public EventRetentionJob(JdbcClient jdbcClient, Clock clock, EventRetentionProperties properties,
                             SingleInstanceJobLock lock) {
        this.jdbcClient = jdbcClient;
        this.clock = clock;
        this.properties = properties;
        this.lock = lock;
    }

    public record Result(int outboxEvents, int notificationDeliveries) {
    }

    @Scheduled(cron = "${walletpay.events.retention.cron:0 30 3 * * *}", zone = "America/Sao_Paulo",
            scheduler = WorkersConfig.MAINTENANCE)
    public void scheduledPurge() {
        lock.runExclusively("event-retention", this::purge);
    }

    public Result purge() {
        Instant now = clock.instant();
        int outbox = deleteInBatches("""
                delete from outbox_events
                where id in (
                    select id from outbox_events
                    where published_at is not null and published_at < :cutoff
                    order by published_at
                    limit :limit
                )
                """, now.minus(properties.publishedOutbox()));
        int deliveries = deleteInBatches("""
                delete from notification_deliveries
                where id in (
                    select id from notification_deliveries
                    where delivered_at < :cutoff
                    order by delivered_at
                    limit :limit
                )
                """, now.minus(properties.notificationDeliveries()));
        log.info("Event retention: removed {} published outbox row(s) and {} notification delivery record(s)",
                outbox, deliveries);
        return new Result(outbox, deliveries);
    }

    private int deleteInBatches(String sql, Instant cutoff) {
        int total = 0;
        int deleted;
        do {
            deleted = jdbcClient.sql(sql)
                    .param("cutoff", cutoff.atOffset(ZoneOffset.UTC))
                    .param("limit", BATCH_SIZE)
                    .update();
            total += deleted;
        } while (deleted == BATCH_SIZE);
        return total;
    }
}
