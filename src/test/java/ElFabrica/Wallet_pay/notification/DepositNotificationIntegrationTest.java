package ElFabrica.Wallet_pay.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ElFabrica.Wallet_pay.common.event.DomainEvent;
import ElFabrica.Wallet_pay.common.event.OutboxPublisherJob;
import ElFabrica.Wallet_pay.notification.push.PushMessage;
import ElFabrica.Wallet_pay.notification.service.DepositReceivedHandler;
import ElFabrica.Wallet_pay.support.AbstractIntegrationTest;
import ElFabrica.Wallet_pay.support.CapturingPushGateway;
import ElFabrica.Wallet_pay.support.MailpitClient;
import ElFabrica.Wallet_pay.support.TestUser;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import tools.jackson.databind.json.JsonMapper;

class DepositNotificationIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private DepositReceivedHandler handler;

    @Autowired
    private OutboxPublisherJob outboxJob;

    @Autowired
    private CapturingPushGateway pushGateway;

    @Autowired
    private MailpitClient mailpitClient;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private MeterRegistry meterRegistry;

    @Autowired
    private RabbitAdmin rabbitAdmin;

    @Value("${walletpay.events.namespace}")
    private String namespace;

    @BeforeEach
    void resetState() {
        pushGateway.sent.clear();
        mailpitClient.clear();
        rabbitAdmin.purgeQueue(namespace + ".walletpay.notifications.MoneyReceived", true);
        rabbitAdmin.purgeQueue(namespace + ".walletpay.notifications.TransferCompleted", true);
    }

    private DomainEvent moneyReceived(UUID receiverUserId, String source) {
        UUID transactionId = UUID.randomUUID();
        Map<String, Object> payload = new HashMap<>();
        payload.put("transactionId", transactionId);
        payload.put("source", source);
        payload.put("receiverUserId", receiverUserId);
        payload.put("receiverWalletId", UUID.randomUUID());
        payload.put("amount", "1250.00");
        payload.put("currency", "BRL");
        payload.put("balanceAfter", "1300.00");
        payload.put("initiatedBy", "USER");
        return new DomainEvent(UUID.randomUUID(), "MoneyReceived", Instant.parse("2026-11-04T17:30:00Z"),
                transactionId, null, jsonMapper.valueToTree(payload));
    }

    @Test
    void depositNotifiesTheOwnerWithoutTheBalance() {
        TestUser ana = createVerifiedUser("Ana Souza", "50.00");

        handler.handle(moneyReceived(ana.userId(), "DEPOSIT"));

        assertThat(pushGateway.sent).singleElement().satisfies(message -> {
            assertThat(message.userId()).isEqualTo(ana.userId());
            assertThat(message.title()).isEqualTo("Depósito confirmado");
            assertThat(message.body()).isEqualTo("Seu depósito de R$ 1.250,00 foi creditado em 04/11/2026 14:30.");
        });
    }

    @Test
    void moneyFromATransferIsLeftToTheTransferNotification() {
        TestUser ana = createVerifiedUser("Ana Souza", "50.00");

        handler.handle(moneyReceived(ana.userId(), "TRANSFER"));

        assertThat(pushGateway.sent).isEmpty();
    }

    @Test
    void unknownUserIsDroppedWithoutException() {
        handler.handle(moneyReceived(UUID.randomUUID(), "DEPOSIT"));

        assertThat(pushGateway.sent).isEmpty();
    }

    @Test
    void redeliveryDoesNotNotifyTwice() {
        TestUser ana = createVerifiedUser("Ana Souza", "50.00");
        DomainEvent event = moneyReceived(ana.userId(), "DEPOSIT");

        handler.handle(event);
        handler.handle(event);

        assertThat(pushGateway.sent).hasSize(1);
    }

    @Test
    void realDepositReachesPushAndEmailThroughTheBroker() throws Exception {
        TestUser ana = createVerifiedUser("Ana Souza", "0.00");
        enableEmail(ana);

        mockMvc.perform(post("/wallets/me/deposits")
                        .header("Authorization", bearer(ana))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": \"100.00\"}"))
                .andExpect(status().isCreated());
        assertThat(outboxJob.publishPending()).as("DepositCompleted + MoneyReceived").isEqualTo(2);

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            assertThat(pushGateway.sent).extracting(PushMessage::userId).containsExactly(ana.userId());
            assertThat(mailpitClient.messages()).singleElement().satisfies(message -> {
                assertThat(message.to()).isEqualTo(ana.email());
                assertThat(message.subject()).isEqualTo("Depósito confirmado");
                assertThat(message.body()).contains("R$ 100,00");
            });
        });
    }

    @Test
    void transferReceiverIsNotifiedOnlyOnce() throws Exception {
        TestUser ana = createVerifiedUser("Ana Souza", "500.00");
        TestUser bruno = createVerifiedUser("Bruno Lima", "0.00");
        double moneyReceivedBefore = handled("MoneyReceived");

        mockMvc.perform(post("/transactions/transfers")
                        .header("Authorization", bearer(ana))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"receiverUserId\": \"%s\", \"amount\": \"100.00\"}".formatted(bruno.userId())))
                .andExpect(status().isCreated());
        outboxJob.publishPending();

        await().atMost(Duration.ofSeconds(15)).until(() -> handled("MoneyReceived") > moneyReceivedBefore);
        await().atMost(Duration.ofSeconds(15)).until(() -> pushGateway.sent.size() == 2);
        assertThat(pushGateway.sent).filteredOn(message -> message.userId().equals(bruno.userId())).hasSize(1);
    }

    private double handled(String type) {
        Timer timer = meterRegistry.find("walletpay.events.handled")
                .tags("consumer", "notifications", "type", type, "outcome", "success").timer();
        return timer == null ? 0 : timer.count();
    }

    private void enableEmail(TestUser user) throws Exception {
        mockMvc.perform(put("/notifications/preferences/EMAIL")
                        .header("Authorization", bearer(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\": true}"))
                .andExpect(status().isOk());
    }
}
