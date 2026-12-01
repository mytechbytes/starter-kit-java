package com.mytechbytes.starterkit.auth.dto;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

/** One of the caller's passkeys. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record PasskeyInfo(UUID id, String name, boolean synced, Instant createdAt, Instant lastUsedAt) {
}
