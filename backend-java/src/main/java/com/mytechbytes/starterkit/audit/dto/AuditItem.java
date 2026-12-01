package com.mytechbytes.starterkit.audit.dto;

import java.time.Instant;
import java.util.UUID;

/** Something recorded: what, when and from where. ip is empty and userAgent null where unknown. */
public record AuditItem(UUID id, String action, Instant at, String ip, String userAgent) {
}
