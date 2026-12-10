package ElFabrica.Wallet_pay.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ElFabrica.Wallet_pay.common.error.ErrorCode;
import ElFabrica.Wallet_pay.support.AbstractIntegrationTest;
import ElFabrica.Wallet_pay.support.TestUser;
import ElFabrica.Wallet_pay.transaction.domain.OperationOrigin;
import ElFabrica.Wallet_pay.transaction.service.TransferCommand;
import ElFabrica.Wallet_pay.transaction.service.TransferService;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

class AuditSystemActorIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private AuditLogger auditLogger;

    @Autowired
    private TransferService transferService;

    private Map<String, Object> onlyEvent(String action) {
        return jdbcTemplate.queryForMap(
                "select actor_type, actor_system, actor_user_id from audit_events where action = ?", action);
    }

    @Test
    void systemEntryIsStoredWithComponentAndOptionalUser() {
        UUID owner = UUID.randomUUID();
        transactionTemplate.executeWithoutResult(status -> auditLogger.record(
                AuditEntry.success(AuditAction.LIMITS_UPDATED, null, Map.of()).bySystem("automation", owner)));

        assertThat(onlyEvent("LIMITS_UPDATED"))
                .containsEntry("actor_type", "SYSTEM")
                .containsEntry("actor_system", "automation")
                .containsEntry("actor_user_id", owner);
    }

    @Test
    void entryWithoutActorOutsideARequestIsAnonymous() {
        transactionTemplate.executeWithoutResult(status -> auditLogger.record(
                AuditEntry.success(AuditAction.LOGOUT, null, Map.of())));

        assertThat(onlyEvent("LOGOUT"))
                .containsEntry("actor_type", "ANONYMOUS")
                .containsEntry("actor_system", null)
                .containsEntry("actor_user_id", null);
    }

    @Test
    void automationTransferIsAuditedAsSystemOnBehalfOfTheSender() {
        TestUser sender = createVerifiedUser("Ana", "100.00");
        TestUser receiver = createVerifiedUser("Bruno", "0.00");

        transferService.transfer(new TransferCommand(sender.userId(), receiver.userId(), "10.00", null, "auto-1",
                OperationOrigin.automation(UUID.randomUUID())));

        assertThat(onlyEvent("TRANSFER_CREATED"))
                .containsEntry("actor_type", "SYSTEM")
                .containsEntry("actor_system", TransferCommand.AUTOMATION_COMPONENT)
                .containsEntry("actor_user_id", sender.userId());
    }

    @Test
    void rejectedAutomationTransferIsAuditedAsSystem() {
        TestUser sender = createVerifiedUser("Ana", "1.00");
        TestUser receiver = createVerifiedUser("Bruno", "0.00");

        try {
            transferService.transfer(new TransferCommand(sender.userId(), receiver.userId(), "10.00", null, "auto-2",
                    OperationOrigin.automation(UUID.randomUUID())));
        } catch (RuntimeException expected) {
            // insufficient balance
        }

        assertThat(onlyEvent("TRANSFER_REJECTED"))
                .containsEntry("actor_type", "SYSTEM")
                .containsEntry("actor_system", TransferCommand.AUTOMATION_COMPONENT);
    }

    @Test
    void userTransferIsStillAuditedAsTheUser() {
        TestUser sender = createVerifiedUser("Ana", "100.00");
        TestUser receiver = createVerifiedUser("Bruno", "0.00");

        transferService.transfer(new TransferCommand(sender.userId(), receiver.userId(), "10.00", null, "user-1"));

        assertThat(onlyEvent("TRANSFER_CREATED"))
                .containsEntry("actor_type", "USER")
                .containsEntry("actor_system", null)
                .containsEntry("actor_user_id", sender.userId());
    }

    @Test
    void databaseRejectsInconsistentActors() {
        String insert = """
                insert into audit_events (id, occurred_at, actor_type, actor_system, actor_user_id, action,
                                          resource_type, outcome, failure_code)
                values (?, now(), ?, ?, ?, 'LOGOUT', 'SESSION', 'SUCCESS', null)
                """;

        assertThatThrownBy(() -> jdbcTemplate.update(insert, UUID.randomUUID(), "SYSTEM", null, null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbcTemplate.update(insert, UUID.randomUUID(), "USER", "automation",
                UUID.randomUUID())).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbcTemplate.update(insert, UUID.randomUUID(), "USER", null, null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbcTemplate.update(insert, UUID.randomUUID(), "ANONYMOUS", null,
                UUID.randomUUID())).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbcTemplate.update(insert, UUID.randomUUID(), "ROBOT", null, null))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void failureCodeStillWorksWithSystemActor() {
        transactionTemplate.executeWithoutResult(status -> auditLogger.record(
                AuditEntry.failure(AuditAction.DEPOSIT_REJECTED, null, ErrorCode.INVALID_AMOUNT, Map.of())
                        .bySystem("automation", null)));

        assertThat(onlyEvent("DEPOSIT_REJECTED")).containsEntry("actor_type", "SYSTEM");
    }
}
