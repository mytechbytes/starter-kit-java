package com.mytechbytes.starterkit.security.dto;

import java.time.Instant;
import java.util.UUID;

/** A try at signing in to the account. reason says why a failed one failed, such as "wrong_credentials". */
public record LoginEntry(UUID id, String method, boolean success, String reason, String browser, String os, String ip,
        Instant at) {
}
