package com.mytechbytes.starterkit.security.dto;

import java.util.UUID;

/** One attempt to sign in. identifier is what was typed, stored only as a keyed hash; reason is why it failed. */
public record LoginAttempt(UUID userId, String identifier, AuthMethod method, boolean success, String reason) {
}
