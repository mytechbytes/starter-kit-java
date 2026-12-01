package com.mytechbytes.starterkit.auth.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A link sent to confirm an address. Only the hash of its token is kept. */
@Entity
@Table(name = "email_verifications")
public class EmailLink {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(nullable = false)
    private String email;

    @Column(nullable = false)
    private String purpose;

    @Column(name = "token_hash", nullable = false)
    private byte[] tokenHash;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "used_at")
    private Instant usedAt;

    protected EmailLink() {
    }

    public EmailLink(UUID id, UUID userId, String email, String purpose, byte[] tokenHash, Instant now,
            Instant expiresAt) {
        this.id = id;
        this.userId = userId;
        this.email = email;
        this.purpose = purpose;
        this.tokenHash = tokenHash;
        this.createdAt = now;
        this.expiresAt = expiresAt;
    }

    public UUID id() {
        return id;
    }

    public UUID userId() {
        return userId;
    }

    public String email() {
        return email;
    }

    public String purpose() {
        return purpose;
    }
}
