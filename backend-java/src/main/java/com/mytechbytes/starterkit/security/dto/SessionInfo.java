package com.mytechbytes.starterkit.security.dto;

import java.time.Instant;
import java.util.UUID;

/** A place the person is signed in. */
public record SessionInfo(UUID id, boolean current, String method, String browser, String os, String device, String ip,
        boolean remember, Instant createdAt, Instant lastActiveAt) {
}
