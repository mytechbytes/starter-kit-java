package com.mytechbytes.starterkit.security.entity;

import java.net.InetAddress;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

@Entity
@Immutable
@Table(name = "login_history")
public class LoginHistory implements Persistable<UUID> {

    @Id
    private UUID id;

    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "identifier_hash")
    private byte[] identifierHash;

    @Column(nullable = false)
    private String method;

    @Column(nullable = false)
    private boolean success;

    @Column(name = "failure_reason")
    private String failureReason;

    @JdbcTypeCode(SqlTypes.INET)
    private InetAddress ip;

    @Column(name = "user_agent")
    private String userAgent;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected LoginHistory() {
    }

    public LoginHistory(UUID id, UUID userId, byte[] identifierHash, String method, boolean success,
            String failureReason, InetAddress ip, String userAgent, Instant createdAt) {
        this.id = id;
        this.userId = userId;
        this.identifierHash = identifierHash;
        this.method = method;
        this.success = success;
        this.failureReason = failureReason;
        this.ip = ip;
        this.userAgent = userAgent;
        this.createdAt = createdAt;
    }

    public String method() {
        return method;
    }

    public boolean success() {
        return success;
    }

    public String failureReason() {
        return failureReason;
    }

    public InetAddress ip() {
        return ip;
    }

    public String userAgent() {
        return userAgent;
    }

    public Instant createdAt() {
        return createdAt;
    }

    @Override
    public UUID getId() {
        return id;
    }

    /** Entries are only ever added: one made here is new, and one read is not saved again. */
    @Override
    public boolean isNew() {
        return true;
    }
}
