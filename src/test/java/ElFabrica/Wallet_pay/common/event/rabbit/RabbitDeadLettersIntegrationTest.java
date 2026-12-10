package ElFabrica.Wallet_pay.common.event.rabbit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import ElFabrica.Wallet_pay.common.event.DeadLetters;
import ElFabrica.Wallet_pay.common.event.DomainEvent;
import ElFabrica.Wallet_pay.common.event.EventHandler;
import ElFabrica.Wallet_pay.common.event.FailedEventsMonitor;
import ElFabrica.Wallet_pay.common.event.ops.DeadLettersEndpoint;
import ElFabrica.Wallet_pay.support.AbstractIntegrationTest;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.json.JsonMapper;

@Import(RabbitDeadLettersIntegrationTest.HandlerConfig.class)
class RabbitDeadLettersIntegrationTest extends AbstractIntegrationTest {

    static class SwitchableHandler implements EventHandler {
        final AtomicBoolean failing = new AtomicBoolean(true);
        final List<DomainEvent> received = new CopyOnWriteArrayList<>();

        @Override
        public String consumerName() {
            return "dlq-test";
        }

        @Override
        public String eventType() {
            return "DlqSample";
        }

        @Override
        public void handle(DomainEvent event) {
            if (failing.get()) {
                throw new IllegalStateException("handler down");
            }
            received.add(event);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class HandlerConfig {
        @Bean
        SwitchableHandler dlqSampleHandler() {
            return new SwitchableHandler();
        }
    }

    @Autowired
    private SwitchableHandler handler;

    @Autowired
    private RabbitEventPublisher publisher;

    @Autowired
    private DeadLettersEndpoint endpoint;

    @Autowired
    private DeadLetters deadLetters;

    @Autowired
    private FailedEventsMonitor monitor;

    @Autowired
    private MeterRegistry meterRegistry;

    @Autowired
    private RabbitTopology topology;

    @Autowired
    private RabbitAdmin rabbitAdmin;

    @Autowired
    private RabbitTemplate rabbitTemplate;

    @Autowired
    private JsonMapper jsonMapper;

    private String dlq() {
        return topology.deadLetterQueueName("dlq-test", "DlqSample");
    }

    @BeforeEach
    void reset() {
        rabbitAdmin.purgeQueue(topology.queueName("dlq-test", "DlqSample"), true);
        rabbitAdmin.purgeQueue(dlq(), true);
        handler.failing.set(true);
        handler.received.clear();
    }

    private DomainEvent publishFailing() {
        DomainEvent event = new DomainEvent(UUID.randomUUID(), "DlqSample", Instant.parse("2026-01-01T10:00:00Z"),
                UUID.randomUUID(), "req-dlq", jsonMapper.valueToTree(Map.of("amount", "10.00")));
        publisher.publish(event);
        return event;
    }

    private long dlqSize() {
        return deadLetters.queues().stream().filter(q -> q.name().equals(dlq())).findFirst().orElseThrow().messages();
    }

    @Test
    void deadLetterQueueIsListedWithItsSize() {
        publishFailing();

        await().atMost(Duration.ofSeconds(30)).until(() -> dlqSize() == 1);

        assertThat(endpoint.queues()).anySatisfy(queue -> {
            assertThat(queue.name()).isEqualTo(dlq());
            assertThat(queue.consumer()).isEqualTo("dlq-test");
            assertThat(queue.eventType()).isEqualTo("DlqSample");
            assertThat(queue.messages()).isEqualTo(1);
        });
    }

    @Test
    void peekDescribesMessagesWithoutRemovingThem() {
        DomainEvent event = publishFailing();
        await().atMost(Duration.ofSeconds(30)).until(() -> dlqSize() == 1);

        List<DeadLetters.DeadLetter> letters = deadLetters.peek(dlq(), 10).orElseThrow();

        assertThat(letters).singleElement().satisfies(letter -> {
            assertThat(letter.eventId()).isEqualTo(event.eventId());
            assertThat(letter.eventType()).isEqualTo("DlqSample");
            assertThat(letter.aggregateId()).isEqualTo(event.aggregateId());
            assertThat(letter.requestId()).isEqualTo("req-dlq");
            assertThat(letter.reason()).isEqualTo("rejected");
            assertThat(letter.deaths()).isEqualTo(1);
            assertThat(letter.readable()).isTrue();
        });
        await().atMost(Duration.ofSeconds(5)).until(() -> dlqSize() == 1);
    }

    @Test
    void unreadableMessageIsStillListed() {
        rabbitTemplate.send("", dlq(), MessageBuilder.withBody("not json".getBytes()).setMessageId("abc").build());
        // Not dlqSize() == 1: a failing message from the previous test may still be in the listener's in-memory
        // retry when the queues are purged and reach the DLQ afterwards.
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                assertThat(deadLetters.peek(dlq(), 10).orElseThrow())
                        .filteredOn(letter -> !letter.readable()).hasSize(1));
    }

    @Test
    void replaySendsMessagesBackToTheHandler() {
        DomainEvent event = publishFailing();
        await().atMost(Duration.ofSeconds(30)).until(() -> dlqSize() == 1);
        handler.failing.set(false);

        assertThat(deadLetters.replay(dlq(), 10)).contains(1);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(handler.received).extracting(DomainEvent::eventId).containsExactly(event.eventId()));
        assertThat(dlqSize()).isZero();
    }

    @Test
    void replayRespectsTheLimit() {
        publishFailing();
        publishFailing();
        await().atMost(Duration.ofSeconds(30)).until(() -> dlqSize() == 2);

        assertThat(deadLetters.replay(dlq(), 1)).contains(1);

        await().atMost(Duration.ofSeconds(30)).until(() -> dlqSize() == 2);
        assertThat(handler.received).isEmpty();
    }

    @Test
    void unknownQueueIsNotFound() {
        String other = topology.queueName("dlq-test", "DlqSample");

        assertThat(deadLetters.peek(other, 10)).isEmpty();
        assertThat(deadLetters.replay(other, 10)).isEmpty();
        assertThat(endpoint.peek("nope", null).getStatus()).isEqualTo(404);
        assertThat(endpoint.replay("nope", null).getStatus()).isEqualTo(404);
    }

    @Test
    void monitorPublishesDeadLetterGauge() {
        publishFailing();
        await().atMost(Duration.ofSeconds(30)).until(() -> dlqSize() == 1);

        monitor.check();

        assertThat(meterRegistry.get("walletpay.events.dead.letters").tag("queue", dlq()).gauge().value())
                .isEqualTo(1);
    }
}
