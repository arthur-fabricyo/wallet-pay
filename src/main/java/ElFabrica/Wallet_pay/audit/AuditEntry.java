package ElFabrica.Wallet_pay.audit;

import ElFabrica.Wallet_pay.common.error.ErrorCode;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * One audit event. The actor is either explicit ({@link #withActor(UUID)} for a user, {@link #bySystem(String, UUID)}
 * for a background component) or, when left unset, taken from the request's security context (USER, else ANONYMOUS).
 * Code that runs outside a request (jobs, event consumers, the automation engine) must set it explicitly.
 *
 * @param actorType   null = infer from the request
 * @param actorSystem the component acting, only for {@link AuditActorType#SYSTEM}
 * @param actorUserId for USER the user; for SYSTEM the user on whose behalf the component acted, if any
 */
public record AuditEntry(
        AuditAction action,
        AuditActorType actorType,
        String actorSystem,
        UUID actorUserId,
        UUID resourceId,
        ErrorCode failureCode,
        Map<String, String> metadata
) {
    static final int MAX_SYSTEM_NAME_LENGTH = 50;

    public AuditEntry {
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
        if ((actorType == AuditActorType.SYSTEM) != (actorSystem != null)) {
            throw new IllegalArgumentException("actorSystem is required for SYSTEM and only for SYSTEM");
        }
        if (actorSystem != null && (actorSystem.isBlank() || actorSystem.length() > MAX_SYSTEM_NAME_LENGTH)) {
            throw new IllegalArgumentException("actorSystem must have 1 to " + MAX_SYSTEM_NAME_LENGTH + " characters");
        }
    }

    public static AuditEntry success(AuditAction action, UUID resourceId, Map<String, String> metadata) {
        return new AuditEntry(action, null, null, null, resourceId, null, metadata);
    }

    public static AuditEntry failure(
            AuditAction action,
            UUID resourceId,
            ErrorCode failureCode,
            Map<String, String> metadata
    ) {
        return new AuditEntry(action, null, null, null, resourceId, failureCode, metadata);
    }

    /** The given user acted (null = unknown: falls back to the request's security context). */
    public AuditEntry withActor(UUID actorUserId) {
        AuditActorType type = actorUserId == null ? null : AuditActorType.USER;
        return new AuditEntry(action, type, null, actorUserId, resourceId, failureCode, metadata);
    }

    /** A background component acted, optionally on behalf of a user (e.g. an automation rule owner). */
    public AuditEntry bySystem(String component, UUID onBehalfOfUserId) {
        return new AuditEntry(action, AuditActorType.SYSTEM, component, onBehalfOfUserId, resourceId, failureCode,
                metadata);
    }

    public AuditOutcome outcome() {
        return failureCode == null ? AuditOutcome.SUCCESS : AuditOutcome.FAILURE;
    }

    static final int MAX_RAW_VALUE_LENGTH = 32;

    /** Bounds a raw client value (e.g. an amount that failed validation) before it goes into append-only metadata. */
    public static String truncateRaw(String value) {
        if (value == null || value.length() <= MAX_RAW_VALUE_LENGTH) {
            return value;
        }
        return value.substring(0, MAX_RAW_VALUE_LENGTH) + "...";
    }

    public static Map<String, String> metadata(Object... keysAndValues) {
        if (keysAndValues.length % 2 != 0) {
            throw new IllegalArgumentException("metadata exige pares de chave e valor");
        }
        Map<String, String> metadata = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            Object value = keysAndValues[i + 1];
            if (value != null) {
                metadata.put((String) keysAndValues[i], value instanceof Enum<?> constant ? constant.name() : value.toString());
            }
        }
        return metadata;
    }
}
