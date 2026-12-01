package com.mytechbytes.starterkit.billing.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Something a team can be on. Its code is for good; a subscription keeps the price agreed when it began. */
@Entity
@Table(name = "plans")
@DynamicUpdate
public class Plan {

    @Id
    private UUID id;

    @Column(nullable = false, updatable = false)
    private String code;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String description;

    @Column(name = "price_minor", nullable = false)
    private long priceMinor;

    @Column(nullable = false)
    private String currency;

    @Column(name = "interval", nullable = false)
    private String interval;

    /** What the plan offers, as a list of sentences, in JSON. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private String features;

    /** The most a team on it may have of each thing limited, by name, in JSON. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private String limits;

    @Column(name = "trial_days", nullable = false)
    private int trialDays;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Plan() {
    }

    public Plan(UUID id, String code, Instant now) {
        this.id = id;
        this.code = code;
        this.createdAt = now;
    }

    public void offer(String limits, int trialDays) {
        this.limits = limits;
        this.trialDays = trialDays;
    }

    public String limits() {
        return limits;
    }

    public int trialDays() {
        return trialDays;
    }

    public void describe(String name, String description, long priceMinor, String currency, String interval,
            String features, boolean active) {
        this.name = name;
        this.description = description;
        this.priceMinor = priceMinor;
        this.currency = currency;
        this.interval = interval;
        this.features = features;
        this.active = active;
    }

    public UUID id() {
        return id;
    }

    public String code() {
        return code;
    }

    public String name() {
        return name;
    }

    public String description() {
        return description;
    }

    public long priceMinor() {
        return priceMinor;
    }

    public String currency() {
        return currency;
    }

    public String interval() {
        return interval;
    }

    public String features() {
        return features;
    }

    public boolean active() {
        return active;
    }
}
