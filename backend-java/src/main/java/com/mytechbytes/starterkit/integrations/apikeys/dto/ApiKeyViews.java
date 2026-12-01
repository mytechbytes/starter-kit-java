package com.mytechbytes.starterkit.integrations.apikeys.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

public final class ApiKeyViews {

    private ApiKeyViews() {
    }

    /**
     * What is known of a key; the key itself is shown once, when it is made. status is "active", "revoked", "expired"
     * or, where whoever made it can do none of what it may, "stopped".
     */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Key(UUID id, String name, String prefix, List<String> permissions, int ratePerMinute, String status,
            String createdBy, Instant createdAt, Instant expiresAt, Instant lastUsedAt, Instant revokedAt) {
    }

    /** A permission a key may be given; grantable says whether the one asking could give it. */
    public record Permission(String permission, String label, boolean grantable) {
    }

    public record Keys(List<Key> items, List<Permission> permissions) {
    }

    /** A key as someone wants it. A rate of 0 is the usual one. */
    public record New(String name, List<String> permissions, int expiresInDays, int ratePerMinute,
            String currentPassword) {
    }
}
