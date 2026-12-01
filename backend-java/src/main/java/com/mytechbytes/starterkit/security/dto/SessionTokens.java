package com.mytechbytes.starterkit.security.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * What holds a sign-in, to be put in cookies. refresh is null when the browser already holds the newest one.
 */
public record SessionTokens(UUID sessionId, String access, Instant accessExpires, String refresh,
        Instant refreshExpires, boolean remember) {

    @Override
    public String toString() {
        return "SessionTokens[" + sessionId + "]";
    }
}
