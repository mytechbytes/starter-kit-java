package com.mytechbytes.starterkit.auth.dto;

import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * What the security screen shows about an account. pendingEmail is a new address waiting for its link to be followed;
 * recentSignIn lets an account without a password make sensitive changes now.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record Overview(boolean hasPassword, String email, boolean emailVerified, String pendingEmail, String phone,
        boolean recentSignIn, TwoStep twoStep, List<Connection> connections, List<String> providers) {

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record TwoStep(boolean enabled, Instant enabledAt, long recoveryCodesLeft) {
    }
}
