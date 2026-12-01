package com.mytechbytes.starterkit.auth.entity;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** A passkey of an account. What is kept of it is public: the secret never leaves the person's device. */
@Entity
@Table(name = "user_passkeys")
public class UserPasskey {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(nullable = false)
    private String name;

    @Column(name = "credential_id", nullable = false)
    private byte[] credentialId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, Object> credential;

    @Column(nullable = false)
    private boolean synced;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "last_used_at")
    private Instant lastUsedAt;

    protected UserPasskey() {
    }

    public UserPasskey(UUID id, UUID userId, String name, byte[] credentialId, Map<String, Object> credential,
            boolean synced, Instant createdAt) {
        this.id = id;
        this.userId = userId;
        this.name = name;
        this.credentialId = credentialId.clone();
        this.credential = credential;
        this.synced = synced;
        this.createdAt = createdAt;
    }

    public UUID id() {
        return id;
    }

    public String name() {
        return name;
    }

    public byte[] credentialId() {
        return credentialId.clone();
    }

    public Map<String, Object> credential() {
        return credential;
    }

    public boolean synced() {
        return synced;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant lastUsedAt() {
        return lastUsedAt;
    }

    public void used(Map<String, Object> now, boolean backedUp, Instant at) {
        credential = now;
        synced = backedUp;
        lastUsedAt = at;
    }
}
