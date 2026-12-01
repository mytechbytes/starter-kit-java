package com.mytechbytes.starterkit.integrations.apikeys.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** A key a program calls the API with. Only its hash is kept. */
@Entity
@Table(name = "api_keys")
public class ApiKey {

    @Id
    private UUID id;

    @Column(name = "team_id", nullable = false, updatable = false)
    private UUID teamId;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String prefix;

    @Column(name = "secret_hash", nullable = false)
    private byte[] secretHash;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false)
    private String[] permissions;

    @Column(name = "rate_per_minute", nullable = false)
    private int ratePerMinute;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "last_used_at")
    private Instant lastUsedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "revoked_by")
    private UUID revokedBy;

    protected ApiKey() {
    }

    public ApiKey(UUID id, UUID teamId, String name, String prefix, byte[] secretHash, String[] permissions,
            int ratePerMinute, UUID createdBy, Instant now, Instant expiresAt) {
        this.id = id;
        this.teamId = teamId;
        this.name = name;
        this.prefix = prefix;
        this.secretHash = secretHash.clone();
        this.permissions = permissions.clone();
        this.ratePerMinute = ratePerMinute;
        this.createdBy = createdBy;
        this.createdAt = now;
        this.expiresAt = expiresAt;
    }

    public boolean works(Instant now) {
        return revokedAt == null && now.isBefore(expiresAt);
    }

    public void revoke(Instant now, UUID by) {
        revokedAt = now;
        revokedBy = by;
    }

    /** Notes a use, at most once a minute. */
    public void used(Instant now) {
        if (lastUsedAt == null || lastUsedAt.isBefore(now.minusSeconds(60))) {
            lastUsedAt = now;
        }
    }

    public UUID id() {
        return id;
    }

    public UUID teamId() {
        return teamId;
    }

    public String name() {
        return name;
    }

    public String[] permissions() {
        return permissions.clone();
    }

    public int ratePerMinute() {
        return ratePerMinute;
    }

    public UUID createdBy() {
        return createdBy;
    }

    public Instant revokedAt() {
        return revokedAt;
    }
}
