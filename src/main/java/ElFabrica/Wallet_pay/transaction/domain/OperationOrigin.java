package ElFabrica.Wallet_pay.transaction.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * Who initiated a money operation. The API always uses {@link #user()}; only internal callers (the automation engine)
 * may pass {@link #automation(UUID)}. Carried into the transaction row and into every event the operation emits, so
 * consumers can tell an automated transfer from a manual one (and avoid one rule triggering another endlessly).
 *
 * @param automationRuleId the rule that ran, only when {@code initiatedBy} is {@code AUTOMATION}
 */
public record OperationOrigin(InitiatedBy initiatedBy, UUID automationRuleId) {

    private static final OperationOrigin USER = new OperationOrigin(InitiatedBy.USER, null);

    public OperationOrigin {
        Objects.requireNonNull(initiatedBy, "initiatedBy");
        if ((initiatedBy == InitiatedBy.AUTOMATION) != (automationRuleId != null)) {
            throw new IllegalArgumentException("automationRuleId is required for AUTOMATION and forbidden for USER");
        }
    }

    public static OperationOrigin user() {
        return USER;
    }

    public static OperationOrigin automation(UUID ruleId) {
        return new OperationOrigin(InitiatedBy.AUTOMATION, Objects.requireNonNull(ruleId, "ruleId"));
    }

    public boolean isAutomation() {
        return initiatedBy == InitiatedBy.AUTOMATION;
    }
}
