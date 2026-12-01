package com.mytechbytes.starterkit.integrations.webhooks.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** An address that is told of a team's events. Its signing secret is kept encrypted. */
@Entity
@Table(name = "webhooks")
public class Webhook {

    @Id
    private UUID id;

    @Column(name = "team_id", nullable = false, updatable = false)
    private UUID teamId;

    @Column(nullable = false)
    private String url = "";

    @Column(nullable = false)
    private String description = "";

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false)
    private String[] events = new String[0];

    @Column(nullable = false)
    private byte[] secret;

    @Column(nullable = false)
    private boolean enabled = true;

    @Column(name = "kept_by", nullable = false)
    private UUID keptBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Webhook() {
    }

    public Webhook(UUID id, UUID teamId, UUID keptBy, Instant now) {
        this.id = id;
        this.teamId = teamId;
        this.keptBy = keptBy;
        this.createdAt = now;
    }

    public void write(String address, String about, String[] chosen, boolean on) {
        url = address;
        description = about;
        events = chosen.clone();
        enabled = on;
    }

    public void secret(byte[] sealed) {
        secret = sealed.clone();
    }

    public void keep(UUID by) {
        keptBy = by;
    }

    public UUID id() {
        return id;
    }

    public UUID teamId() {
        return teamId;
    }

    public String url() {
        return url;
    }

    public String description() {
        return description;
    }

    public String[] events() {
        return events.clone();
    }

    public byte[] secret() {
        return secret.clone();
    }

    public boolean enabled() {
        return enabled;
    }

    public UUID keptBy() {
        return keptBy;
    }
}
