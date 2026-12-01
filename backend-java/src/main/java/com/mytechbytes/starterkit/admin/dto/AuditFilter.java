package com.mytechbytes.starterkit.admin.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Which entries of the audit log. Null and empty values do not narrow it. userId keeps to what a person did and what
 * was done to their account; without leaves out actions that say little.
 */
public record AuditFilter(String search, String category, UUID actorId, UUID userId, UUID teamId, Instant from,
        Instant before, List<String> without) {

    public static AuditFilter about(UUID userId) {
        return new AuditFilter("", null, null, userId, null, null, null, List.of());
    }
}
