package ElFabrica.Wallet_pay.common.event.rabbit;

import ElFabrica.Wallet_pay.common.event.DeadLetters;
import ElFabrica.Wallet_pay.common.event.DomainEvent;
import ElFabrica.Wallet_pay.common.event.EventHandler;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.GetResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.support.DefaultMessagePropertiesConverter;
import org.springframework.amqp.rabbit.support.MessagePropertiesConverter;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** RabbitMQ implementation of {@link DeadLetters}: the {@code .dlq} queue of each {@link EventHandler}. */
@Component
public class RabbitDeadLetters implements DeadLetters {

    private static final Logger log = LoggerFactory.getLogger(RabbitDeadLetters.class);
    private static final long CONFIRM_TIMEOUT_MILLIS = 5_000;

    private final List<EventHandler> handlers;
    private final RabbitTopology topology;
    private final AmqpAdmin amqpAdmin;
    private final RabbitTemplate rabbitTemplate;
    private final JsonMapper jsonMapper;
    private final MessagePropertiesConverter propertiesConverter = new DefaultMessagePropertiesConverter();

    public RabbitDeadLetters(List<EventHandler> handlers, RabbitTopology topology, AmqpAdmin amqpAdmin,
                             RabbitTemplate rabbitTemplate, JsonMapper jsonMapper) {
        this.handlers = handlers;
        this.topology = topology;
        this.amqpAdmin = amqpAdmin;
        this.rabbitTemplate = rabbitTemplate;
        this.jsonMapper = jsonMapper;
    }

    @Override
    public List<QueueInfo> queues() {
        return handlers.stream()
                .map(handler -> new QueueInfo(topology.deadLetterQueueName(handler), handler.consumerName(),
                        handler.eventType(), messageCount(topology.deadLetterQueueName(handler))))
                .toList();
    }

    @Override
    public Optional<List<DeadLetter>> peek(String queue, int limit) {
        return handlerFor(queue).map(handler -> rabbitTemplate.execute(channel -> {
            List<DeadLetter> letters = new ArrayList<>();
            long lastTag = -1;
            for (int i = 0; i < limit; i++) {
                GetResponse response = channel.basicGet(queue, false);
                if (response == null) {
                    break;
                }
                lastTag = response.getEnvelope().getDeliveryTag();
                letters.add(describe(response));
            }
            if (lastTag >= 0) {
                // Give everything back untouched: peeking must not consume.
                channel.basicNack(lastTag, true, true);
            }
            return letters;
        }));
    }

    @Override
    public Optional<Integer> replay(String queue, int limit) {
        return handlerFor(queue).map(handler -> {
            String target = topology.queueName(handler);
            Integer replayed = rabbitTemplate.execute(channel -> replay(channel, queue, target, limit));
            log.info("Replayed {} message(s) from {} to {}", replayed, queue, target);
            return replayed;
        });
    }

    private int replay(Channel channel, String queue, String target, int limit) throws Exception {
        channel.confirmSelect();
        int replayed = 0;
        for (int i = 0; i < limit; i++) {
            GetResponse response = channel.basicGet(queue, false);
            if (response == null) {
                break;
            }
            long tag = response.getEnvelope().getDeliveryTag();
            try {
                // Default exchange, routed straight to the handler's queue; x-death is kept, so a message that dies
                // again shows a higher death count.
                channel.basicPublish("", target, response.getProps(), response.getBody());
                channel.waitForConfirmsOrDie(CONFIRM_TIMEOUT_MILLIS);
            } catch (Exception e) {
                channel.basicNack(tag, false, true);
                throw e;
            }
            channel.basicAck(tag, false);
            replayed++;
        }
        return replayed;
    }

    private DeadLetter describe(GetResponse response) {
        MessageProperties properties = propertiesConverter.toMessageProperties(
                response.getProps(), response.getEnvelope(), "UTF-8");
        String reason = null;
        long deaths = 0;
        List<Map<String, ?>> xDeath = properties.getXDeathHeader();
        if (xDeath != null && !xDeath.isEmpty()) {
            Map<String, ?> latest = xDeath.getFirst();
            reason = String.valueOf(latest.get("reason"));
            for (Map<String, ?> death : xDeath) {
                if (death.get("count") instanceof Number count) {
                    deaths += count.longValue();
                }
            }
        }
        try {
            DomainEvent event = jsonMapper.readValue(response.getBody(), DomainEvent.class);
            return new DeadLetter(event.eventId(), event.type(), event.aggregateId(), event.requestId(),
                    event.occurredAt(), reason, deaths, true);
        } catch (RuntimeException e) {
            return new DeadLetter(parseUuid(properties.getMessageId()), null, null, null, null, reason, deaths, false);
        }
    }

    private Optional<EventHandler> handlerFor(String queue) {
        return handlers.stream().filter(handler -> topology.deadLetterQueueName(handler).equals(queue)).findFirst();
    }

    private long messageCount(String queue) {
        Properties properties = amqpAdmin.getQueueProperties(queue);
        if (properties == null) {
            return 0;
        }
        Object count = properties.get(org.springframework.amqp.rabbit.core.RabbitAdmin.QUEUE_MESSAGE_COUNT);
        return count instanceof Number number ? number.longValue() : 0;
    }

    private static UUID parseUuid(String value) {
        try {
            return value == null ? null : UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
