package ElFabrica.Wallet_pay.transaction.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ElFabrica.Wallet_pay.transaction.service.TransferCommand;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OperationOriginTest {

    @Test
    void userOriginHasNoRule() {
        assertThat(OperationOrigin.user().initiatedBy()).isEqualTo(InitiatedBy.USER);
        assertThat(OperationOrigin.user().automationRuleId()).isNull();
        assertThat(OperationOrigin.user().isAutomation()).isFalse();
    }

    @Test
    void automationOriginRequiresARule() {
        UUID ruleId = UUID.randomUUID();

        assertThat(OperationOrigin.automation(ruleId).automationRuleId()).isEqualTo(ruleId);
        assertThat(OperationOrigin.automation(ruleId).isAutomation()).isTrue();
        assertThatThrownBy(() -> new OperationOrigin(InitiatedBy.AUTOMATION, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OperationOrigin(InitiatedBy.USER, ruleId))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void transferCommandDefaultsToUser() {
        TransferCommand command = new TransferCommand(UUID.randomUUID(), UUID.randomUUID(), "1.00", null, "k");
        TransferCommand withNull = new TransferCommand(UUID.randomUUID(), UUID.randomUUID(), "1.00", null, "k", null);

        assertThat(command.origin()).isEqualTo(OperationOrigin.user());
        assertThat(withNull.origin()).isEqualTo(OperationOrigin.user());
    }
}
