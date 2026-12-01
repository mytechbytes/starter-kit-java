package com.mytechbytes.starterkit.auth.dto;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonInclude;

/** A provider connected to an account. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record Connection(String provider, String email, Instant connectedAt, Instant lastUsedAt) {
}
