package ElFabrica.Wallet_pay.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ElFabrica.Wallet_pay.support.AbstractIntegrationTest;
import ElFabrica.Wallet_pay.support.TestUser;
import ElFabrica.Wallet_pay.transaction.domain.OperationOrigin;
import ElFabrica.Wallet_pay.transaction.service.TransferCommand;
import ElFabrica.Wallet_pay.transaction.service.TransferService;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class TransferOriginIntegrationTest extends AbstractIntegrationTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Autowired
    private TransferService transferService;

    @Test
    void apiTransferIsMarkedAsInitiatedByTheUser() throws Exception {
        TestUser sender = createVerifiedUser("Ana", "100.00");
        TestUser receiver = createVerifiedUser("Bruno", "0.00");

        mockMvc.perform(post("/transactions/transfers")
                        .header("Authorization", bearer(sender))
                        .header("Idempotency-Key", "api-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"receiverUserId": "%s", "amount": "10.00"}
                                """.formatted(receiver.userId())))
                .andExpect(status().isCreated());

        assertThat(jdbcTemplate.queryForMap("select initiated_by, automation_rule_id from transactions"))
                .containsEntry("initiated_by", "USER")
                .containsEntry("automation_rule_id", null);
        assertThat(payloadsByType().values()).hasSize(2).allSatisfy(payload -> {
            assertThat(payload.path("initiatedBy").asString()).isEqualTo("USER");
            assertThat(payload.path("automationRuleId").isNull()).isTrue();
        });
    }

    @Test
    void automationTransferCarriesTheRuleIntoTransactionEventsAndAudit() {
        TestUser sender = createVerifiedUser("Ana", "100.00");
        TestUser receiver = createVerifiedUser("Bruno", "0.00");
        UUID ruleId = UUID.randomUUID();

        transferService.transfer(new TransferCommand(sender.userId(), receiver.userId(), "10.00", null, "auto-1",
                OperationOrigin.automation(ruleId)));

        assertThat(jdbcTemplate.queryForMap("select initiated_by, automation_rule_id from transactions"))
                .containsEntry("initiated_by", "AUTOMATION")
                .containsEntry("automation_rule_id", ruleId);
        assertThat(payloadsByType()).containsOnlyKeys("TransferCompleted", "MoneyReceived");
        assertThat(payloadsByType().values()).allSatisfy(payload -> {
            assertThat(payload.path("initiatedBy").asString()).isEqualTo("AUTOMATION");
            assertThat(payload.path("automationRuleId").asString()).isEqualTo(ruleId.toString());
        });
        assertThat(jdbcTemplate.queryForObject("""
                select metadata ->> 'automationRuleId' from audit_events where action = 'TRANSFER_CREATED'
                """, String.class)).isEqualTo(ruleId.toString());
        assertThat(jdbcTemplate.queryForObject(
                "select initiated_by from transactions_aud", String.class)).isEqualTo("AUTOMATION");
    }

    @Test
    void depositIsMarkedAsInitiatedByTheUser() throws Exception {
        TestUser user = createVerifiedUser("Ana", "0.00");

        mockMvc.perform(post("/wallets/me/deposits")
                        .header("Authorization", bearer(user))
                        .header("Idempotency-Key", "dep-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": \"10.00\"}"))
                .andExpect(status().isCreated());

        assertThat(jdbcTemplate.queryForObject("select initiated_by from transactions", String.class))
                .isEqualTo("USER");
        assertThat(payloadsByType().values()).hasSize(2)
                .allSatisfy(payload -> assertThat(payload.path("initiatedBy").asString()).isEqualTo("USER"));
    }

    @Test
    void databaseRejectsInconsistentOrigin() {
        TestUser sender = createVerifiedUser("Ana", "100.00");
        TestUser receiver = createVerifiedUser("Bruno", "0.00");
        transferService.transfer(new TransferCommand(sender.userId(), receiver.userId(), "10.00", null, "k-1"));

        assertThatThrownBy(() -> jdbcTemplate.update("update transactions set initiated_by = 'AUTOMATION'"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbcTemplate.update("update transactions set automation_rule_id = ?",
                UUID.randomUUID()))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbcTemplate.update("update transactions set initiated_by = 'SYSTEM'"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private Map<String, JsonNode> payloadsByType() {
        Map<String, JsonNode> payloads = new HashMap<>();
        for (Map<String, Object> row : jdbcTemplate.queryForList(
                "select event_type, payload::text as payload from outbox_events")) {
            payloads.put((String) row.get("event_type"), jsonMapper.readTree((String) row.get("payload")));
        }
        return payloads;
    }
}
