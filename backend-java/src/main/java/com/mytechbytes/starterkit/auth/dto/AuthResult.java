package com.mytechbytes.starterkit.auth.dto;

import java.util.UUID;

import com.mytechbytes.starterkit.security.dto.SessionTokens;

/**
 * An {@link Outcome} with what goes with it: the new session's tokens when signed in; the token of what waits to be
 * completed when registration or linking is required.
 */
public record AuthResult(Outcome outcome, UUID userId, SessionTokens tokens, String pending) {

    public static AuthResult of(Outcome outcome) {
        return new AuthResult(outcome, null, null, null);
    }

    @Override
    public String toString() {
        return "AuthResult[" + outcome + "]";
    }
}
