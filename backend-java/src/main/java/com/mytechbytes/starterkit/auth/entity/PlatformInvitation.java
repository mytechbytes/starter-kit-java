package com.mytechbytes.starterkit.auth.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A link by which someone an administrator added takes up their account. Only the hash of its token is kept. */
@Entity
@Table(name = "user_invitations")
public class PlatformInvitation {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "invited_by")
    private UUID invitedBy;

    @Column(name = "token_hash", nullable = false)
    private byte[] tokenHash;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "accepted_at")
    private Instant acceptedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    protected PlatformInvitation() {
    }

    public PlatformInvitation(UUID id, UUID userId, UUID invitedBy, byte[] tokenHash, Instant now, Instant expiresAt) {
        this.id = id;
        this.userId = userId;
        this.invitedBy = invitedBy;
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
}
