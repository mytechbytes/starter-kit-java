package com.mytechbytes.starterkit.audit.entity;

import java.net.InetAddress;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

/** One thing that happened. The database refuses to change or remove it. */
@Entity
@Immutable
@Table(name = "audit_logs")
public class AuditLog implements Persistable<UUID> {

    @Id
    private UUID id;

    @Column(name = "actor_user_id")
    private UUID actorUserId;

    @Column(name = "team_id")
    private UUID teamId;

    @Column(nullable = false)
    private String category;

    @Column(nullable = false)
    private String action;

    @Column(name = "target_type", nullable = false)
    private String targetType;

    @Column(name = "target_id")
    private UUID targetId;

    @JdbcTypeCode(SqlTypes.INET)
    private InetAddress ip;

    @Column(name = "user_agent")
    private String userAgent;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, Object> metadata;

    /** Set by the database, so an entry not yet read back has none. */
    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    /** The id is chosen here, so this says whether the entry has yet to be added: it is only ever added. */
    @Transient
    private boolean added;

    protected AuditLog() {
        this.added = true; // read from the database
    }

    public AuditLog(UUID id, UUID actorUserId, UUID teamId, String category, String action, String targetType,
            UUID targetId, InetAddress ip, String userAgent, Map<String, Object> metadata) {
        this.id = id;
        this.actorUserId = actorUserId;
        this.teamId = teamId;
        this.category = category;
        this.action = action;
        this.targetType = targetType;
        this.targetId = targetId;
        this.ip = ip;
        this.userAgent = userAgent;
        this.metadata = metadata;
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return !added;
    }

    @PostPersist
    void persisted() {
        added = true;
    }

    public UUID id() {
        return id;
    }

    public UUID actorUserId() {
        return actorUserId;
    }

    public String action() {
        return action;
    }

    public InetAddress ip() {
        return ip;
    }

    public Map<String, Object> metadata() {
        return metadata;
    }

    public String userAgent() {
        return userAgent;
    }

    public Instant createdAt() {
        return createdAt;
    }
}
