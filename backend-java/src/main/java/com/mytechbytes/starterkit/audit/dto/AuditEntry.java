package com.mytechbytes.starterkit.audit.dto;

import java.util.Map;
import java.util.UUID;

/**
 * What a service says happened. Who did it and from where are not part of it: the recorder knows. {@code metadata} must
 * never hold passwords, tokens or codes.
 */
public record AuditEntry(Category category, String action, String targetType, UUID targetId, UUID teamId,
        Map<String, Object> metadata) {

    /** Groups entries, so that for example a person's security activity can be shown on its own. */
    public enum Category { SECURITY, ACCOUNT, TEAM, BILLING, ADMIN }

    public AuditEntry {
        if (category == null || action == null || action.isBlank() || targetType == null || targetType.isBlank()) {
            throw new IllegalArgumentException("an audit entry needs a category, an action and what it was done to");
        }
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
    }

    public static AuditEntry of(Category category, String action, String targetType, UUID targetId) {
        return new AuditEntry(category, action, targetType, targetId, null, Map.of());
    }
}
