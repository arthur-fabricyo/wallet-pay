package ElFabrica.Wallet_pay.common.worker;

import static org.assertj.core.api.Assertions.assertThat;

import ElFabrica.Wallet_pay.common.event.DomainEvent;
import ElFabrica.Wallet_pay.common.event.EventPublisher;
import ElFabrica.Wallet_pay.common.event.EventRetentionJob;
import ElFabrica.Wallet_pay.common.event.FailedEventsMonitor;
import ElFabrica.Wallet_pay.common.event.OutboxPublisherJob;
import ElFabrica.Wallet_pay.common.event.OutboxRecorder;
import ElFabrica.Wallet_pay.common.event.OutboxWorkers;
import ElFabrica.Wallet_pay.common.idempotency.IdempotencyKeyCleanupJob;
import ElFabrica.Wallet_pay.support.AbstractIntegrationTest;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import tools.jackson.databind.json.JsonMapper;

@Import(WorkersIntegrationTest.PublisherConfig.class)
class WorkersIntegrationTest extends AbstractIntegrationTest {

    /** Counts publishes per event and slows each one down a little, so parallel workers really overlap. */
    static class CountingPublisher implements EventPublisher {
        final Map<UUID, AtomicInteger> counts = new ConcurrentHashMap<>();
        final Map<String, Boolean> threads = new ConcurrentHashMap<>();

        @Override
        public void publish(DomainEvent event) {
            counts.computeIfAbsent(event.eventId(), id -> new AtomicInteger()).incrementAndGet();
            threads.put(Thread.currentThread().getName(), true);
            try {
                Thread.sleep(2);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class PublisherConfig {
        @Bean
        @Primary
        CountingPublisher countingPublisher() {
            return new CountingPublisher();
        }
    }

    @Autowired
    private CountingPublisher publisher;

    @Autowired
    private OutboxPublisherJob job;

    @Autowired
    private OutboxRecorder recorder;

    @Autowired
    private OutboxWorkers outboxWorkers;

    @Autowired
    @Qualifier(WorkersConfig.OUTBOX)
    private ThreadPoolTaskScheduler outboxScheduler;

    @Autowired
    @Qualifier(WorkersConfig.MAINTENANCE)
    private ThreadPoolTaskScheduler maintenanceScheduler;

    @Autowired
    private SingleInstanceJobLock lock;

    @Autowired
    private JsonMapper jsonMapper;

    @BeforeEach
    void reset() {
        publisher.counts.clear();
        publisher.threads.clear();
    }

    @Test
    void workerGroupsHaveTheirOwnNamedThreads() {
        assertThat(outboxWorkers.workers()).isEqualTo(2);
        assertThat(outboxScheduler.getPoolSize()).isEqualTo(2);
        assertThat(outboxScheduler.getThreadNamePrefix()).isEqualTo("outbox-worker-");
        assertThat(maintenanceScheduler.getPoolSize()).isEqualTo(1);
        assertThat(maintenanceScheduler.getThreadNamePrefix()).isEqualTo("maintenance-worker-");
    }

    @Test
    void maintenanceJobsRunOnTheMaintenanceWorkers() throws Exception {
        List<Method> scheduled = new ArrayList<>();
        for (Class<?> type : List.of(EventRetentionJob.class, FailedEventsMonitor.class,
                IdempotencyKeyCleanupJob.class, OutboxPublisherJob.class)) {
            for (Method method : type.getDeclaredMethods()) {
                if (method.isAnnotationPresent(Scheduled.class)) {
                    scheduled.add(method);
                }
            }
        }

        assertThat(scheduled).hasSize(3).allSatisfy(method ->
                assertThat(method.getAnnotation(Scheduled.class).scheduler()).isEqualTo(WorkersConfig.MAINTENANCE));
    }

    @Test
    void aBusyMaintenanceWorkerDoesNotDelayTheOutboxWorkers() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        maintenanceScheduler.submit(() -> {
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        try {
            AtomicReference<String> ranOn = new AtomicReference<>();
            outboxScheduler.submit(() -> ranOn.set(Thread.currentThread().getName())).get(5, TimeUnit.SECONDS);

            assertThat(ranOn.get()).startsWith("outbox-worker-");
        } finally {
            release.countDown();
        }
    }

    @Test
    void parallelOutboxWorkersPublishEachEventExactlyOnce() throws Exception {
        int events = 300;
        transactionTemplate.executeWithoutResult(status -> {
            for (int i = 0; i < events; i++) {
                recorder.record(new DomainEvent(UUID.randomUUID(), "Sample", Instant.now(), UUID.randomUUID(), null,
                        jsonMapper.valueToTree(Map.of("i", 1))));
            }
        });

        List<CompletableFuture<Void>> runs = new ArrayList<>();
        for (int worker = 0; worker < 2; worker++) {
            runs.add(outboxScheduler.submitCompletable(() -> {
                while (job.publishPending() > 0) {
                    // keep draining
                }
            }));
        }
        CompletableFuture.allOf(runs.toArray(CompletableFuture[]::new)).get(60, TimeUnit.SECONDS);

        assertThat(publisher.counts).hasSize(events);
        assertThat(publisher.counts.values()).allSatisfy(count -> assertThat(count.get()).isEqualTo(1));
        assertThat(publisher.threads.keySet()).allSatisfy(name -> assertThat(name).startsWith("outbox-worker-"));
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from outbox_events where published_at is null", Long.class)).isZero();
    }

    @Test
    void singleInstanceJobSkipsWhileAnotherHoldsTheLock() throws Exception {
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CompletableFuture<Boolean> first = CompletableFuture.supplyAsync(() -> lock.runExclusively("test-job", () -> {
            inside.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        assertThat(inside.await(10, TimeUnit.SECONDS)).isTrue();

        AtomicInteger secondRuns = new AtomicInteger();
        assertThat(lock.runExclusively("test-job", secondRuns::incrementAndGet)).isFalse();
        assertThat(lock.runExclusively("other-job", secondRuns::incrementAndGet)).isTrue();
        assertThat(secondRuns).hasValue(1);

        release.countDown();
        assertThat(first.get(10, TimeUnit.SECONDS)).isTrue();
        assertThat(lock.runExclusively("test-job", secondRuns::incrementAndGet)).isTrue();
        assertThat(secondRuns).hasValue(2);
    }

    @Test
    void lockIsReleasedWhenTheJobFails() {
        try {
            lock.runExclusively("failing-job", () -> {
                throw new IllegalStateException("boom");
            });
        } catch (IllegalStateException expected) {
            // the job's own failure propagates
        }

        assertThat(lock.runExclusively("failing-job", () -> { })).isTrue();
    }
}
