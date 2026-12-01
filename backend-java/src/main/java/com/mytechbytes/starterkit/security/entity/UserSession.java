package com.mytechbytes.starterkit.security.entity;

import java.net.InetAddress;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** One sign-in on one device. */
@Entity
@Table(name = "user_sessions")
public class UserSession {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "auth_method", nullable = false)
    private String authMethod;

    @Column(nullable = false)
    private boolean remember;

    @JdbcTypeCode(SqlTypes.INET)
    private InetAddress ip;

    @Column(name = "user_agent")
    private String userAgent;

    @Column(nullable = false)
    private String browser;

    @Column(nullable = false)
    private String os;

    @Column(nullable = false)
    private String device;

    @Column(name = "active_team_id")
    private UUID activeTeamId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "last_active_at", nullable = false)
    private Instant lastActiveAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "revoke_reason")
    private String revokeReason;

    @Column(name = "mfa_verified_at")
    private Instant mfaVerifiedAt;

    /** Who is looking, and from which of their sign-ins; set for a view of someone else's account. */
    @Column(name = "impersonator_id", updatable = false)
    private UUID viewerId;

    @Column(name = "impersonator_session_id", updatable = false)
    private UUID viewerSessionId;

    protected UserSession() {
    }

    /** A view of an account by someone else: a session of the account that names who is looking. */
    public static UserSession view(UUID id, UUID userId, InetAddress ip, String userAgent, String browser, String os,
            String device, Instant now, Instant expiresAt, UUID viewerId, UUID viewerSessionId) {
        var session = new UserSession(id, userId, "support", false, ip, userAgent, browser, os, device, now, expiresAt,
                false);
        session.viewerId = viewerId;
        session.viewerSessionId = viewerSessionId;
        return session;
    }

    public UUID viewerId() {
        return viewerId;
    }

    public UUID viewerSessionId() {
        return viewerSessionId;
    }

    public UserSession(UUID id, UUID userId, String authMethod, boolean remember, InetAddress ip, String userAgent,
            String browser, String os, String device, Instant now, Instant expiresAt, boolean secondFactor) {
        this.id = id;
        this.userId = userId;
        this.authMethod = authMethod;
        this.remember = remember;
        this.ip = ip;
        this.userAgent = userAgent;
        this.browser = browser;
        this.os = os;
        this.device = device;
        this.createdAt = now;
        this.lastActiveAt = now;
        this.expiresAt = expiresAt;
        this.mfaVerifiedAt = secondFactor ? now : null;
    }

    public UUID id() {
        return id;
    }

    public UUID userId() {
        return userId;
    }

    public String authMethod() {
        return authMethod;
    }

    public InetAddress ip() {
        return ip;
    }

    public String browser() {
        return browser;
    }

    public String os() {
        return os;
    }

    public String device() {
        return device;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public boolean remember() {
        return remember;
    }

    public UUID activeTeamId() {
        return activeTeamId;
    }

    public Instant lastActiveAt() {
        return lastActiveAt;
    }

    public Instant expiresAt() {
        return expiresAt;
    }

    public boolean runs(Instant now) {
        return revokedAt == null && now.isBefore(expiresAt);
    }

    public boolean revoked() {
        return revokedAt != null;
    }

    public void touch(Instant now) {
        lastActiveAt = now;
    }

    public void activeTeam(UUID team) {
        activeTeamId = team;
    }

    public void revoke(Instant now, String reason) {
        if (revokedAt == null) {
            revokedAt = now;
            revokeReason = reason;
        }
    }
}
