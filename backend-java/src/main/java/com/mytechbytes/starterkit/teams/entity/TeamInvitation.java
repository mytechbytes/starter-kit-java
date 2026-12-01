package com.mytechbytes.starterkit.teams.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** An offer of a place in a team, made to an email address. Only the hash of its link's token is kept. */
@Entity
@Table(name = "team_invitations")
public class TeamInvitation {

    public static final String PENDING = "pending";

    @Id
    private UUID id;

    @Column(name = "team_id", nullable = false)
    private UUID teamId;

    @Column(nullable = false)
    private String email;

    @Column(name = "role_id")
    private UUID roleId;

    @Column(name = "token_hash", nullable = false)
    private byte[] tokenHash;

    @Column(nullable = false)
    private String status;

    @Column(name = "invited_by")
    private UUID invitedBy;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "sent_count", nullable = false)
    private int sentCount;

    @Column(name = "last_sent_at", nullable = false)
    private Instant lastSentAt;

    @Column(name = "responded_at")
    private Instant respondedAt;

    protected TeamInvitation() {
    }

    public TeamInvitation(UUID id, UUID teamId, String email, UUID roleId, byte[] tokenHash, UUID invitedBy,
            Instant expiresAt, Instant now) {
        this.id = id;
        this.teamId = teamId;
        this.email = email;
        this.roleId = roleId;
        this.tokenHash = tokenHash.clone();
        this.status = PENDING;
        this.invitedBy = invitedBy;
        this.expiresAt = expiresAt;
        this.sentCount = 1;
        this.lastSentAt = now;
    }

    public UUID id() {
        return id;
    }

    public UUID teamId() {
        return teamId;
    }

    public String email() {
        return email;
    }

    public UUID roleId() {
        return roleId;
    }

    public String status() {
        return status;
    }

    public UUID invitedBy() {
        return invitedBy;
    }

    public Instant expiresAt() {
        return expiresAt;
    }

    public Instant lastSentAt() {
        return lastSentAt;
    }

    /** Whether it can still be answered. */
    public boolean open(Instant now) {
        return status.equals(PENDING) && now.isBefore(expiresAt);
    }

    public void answer(String how, Instant now) {
        if (status.equals(PENDING)) {
            status = how;
            respondedAt = now;
        }
    }

    /** Sent again with a new link, which replaces the old one. */
    public void renew(byte[] hash, UUID by, Instant until, Instant now) {
        tokenHash = hash.clone();
        invitedBy = by;
        expiresAt = until;
        sentCount++;
        lastSentAt = now;
    }
}
