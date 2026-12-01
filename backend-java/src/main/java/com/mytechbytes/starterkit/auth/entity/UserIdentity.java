package com.mytechbytes.starterkit.auth.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A provider connected to an account. issuer and subject name the person for good; nothing else does. */
@Entity
@Table(name = "user_identities")
public class UserIdentity {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(nullable = false)
    private String provider;

    @Column(nullable = false)
    private String issuer;

    @Column(nullable = false)
    private String subject;

    private String email;

    @Column(name = "email_verified", nullable = false)
    private boolean emailVerified;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "last_used_at")
    private Instant lastUsedAt;

    protected UserIdentity() {
    }

    public UserIdentity(UUID id, UUID userId, String provider, String issuer, String subject, String email,
            boolean emailVerified, Instant now) {
        this.id = id;
        this.userId = userId;
        this.provider = provider;
        this.issuer = issuer;
        this.subject = subject;
        this.email = email;
        this.emailVerified = emailVerified;
        this.createdAt = now;
    }

    public UUID userId() {
        return userId;
    }

    public String provider() {
        return provider;
    }

    public String email() {
        return email;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant lastUsedAt() {
        return lastUsedAt;
    }

    public void used(String latestEmail, boolean verified, Instant at) {
        email = latestEmail;
        emailVerified = verified;
        lastUsedAt = at;
    }
}
