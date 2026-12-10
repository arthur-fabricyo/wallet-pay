package ElFabrica.Wallet_pay.wallet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ElFabrica.Wallet_pay.support.AbstractIntegrationTest;
import ElFabrica.Wallet_pay.support.TestUser;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class DepositOutboxIntegrationTest extends AbstractIntegrationTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void depositWritesDepositCompletedAndMoneyReceived() throws Exception {
        TestUser user = createVerifiedUser("Ana", "20.00");

        String body = deposit(user, "80.00", "dep-1").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String transactionId = jsonMapper.readTree(body).path("transactionId").asString();

        Map<String, JsonNode> payloads = payloadsByType();
        assertThat(payloads).containsOnlyKeys("DepositCompleted", "MoneyReceived");
        assertThat(jdbcTemplate.queryForList("select distinct aggregate_id::text from outbox_events", String.class))
                .containsExactly(transactionId);

        JsonNode completed = payloads.get("DepositCompleted");
        assertThat(completed.path("transactionId").asString()).isEqualTo(transactionId);
        assertThat(completed.path("userId").asString()).isEqualTo(user.userId().toString());
        assertThat(completed.path("walletId").asString()).isEqualTo(user.walletId().toString());
        assertThat(completed.path("amount").asString()).isEqualTo("80.00");
        assertThat(completed.path("currency").asString()).isEqualTo("BRL");
        assertThat(completed.path("balanceAfter").asString()).isEqualTo("100.00");

        JsonNode received = payloads.get("MoneyReceived");
        assertThat(received.path("transactionId").asString()).isEqualTo(transactionId);
        assertThat(received.path("source").asString()).isEqualTo("DEPOSIT");
        assertThat(received.path("receiverUserId").asString()).isEqualTo(user.userId().toString());
        assertThat(received.path("receiverWalletId").asString()).isEqualTo(user.walletId().toString());
        assertThat(received.path("senderUserId").isNull()).isTrue();
        assertThat(received.path("amount").asString()).isEqualTo("80.00");
        assertThat(received.path("balanceAfter").asString()).isEqualTo("100.00");
    }

    @Test
    void idempotentReplayDoesNotDuplicateEvents() throws Exception {
        TestUser user = createVerifiedUser("Ana", "0.00");

        deposit(user, "10.00", "same-key").andExpect(status().isCreated());
        deposit(user, "10.00", "same-key");

        assertThat(outboxRows()).isEqualTo(2);
    }

    @Test
    void rejectedDepositWritesNoEvent() throws Exception {
        TestUser user = createVerifiedUser("Ana", "0.00");

        deposit(user, "0.00", "dep-zero").andExpect(status().is4xxClientError());

        assertThat(outboxRows()).isZero();
    }

    private Map<String, JsonNode> payloadsByType() {
        Map<String, JsonNode> payloads = new HashMap<>();
        for (Map<String, Object> row : jdbcTemplate.queryForList(
                "select event_type, payload::text as payload from outbox_events")) {
            payloads.put((String) row.get("event_type"), jsonMapper.readTree((String) row.get("payload")));
        }
        return payloads;
    }

    private long outboxRows() {
        return jdbcTemplate.queryForObject("select count(*) from outbox_events", Long.class);
    }

    private ResultActions deposit(TestUser user, String amount, String key) throws Exception {
        return mockMvc.perform(post("/wallets/me/deposits")
                .header("Authorization", bearer(user))
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"amount": "%s"}
                        """.formatted(amount)));
    }
}
