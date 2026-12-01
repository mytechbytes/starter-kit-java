package com.mytechbytes.starterkit.billing.entity;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.DynamicUpdate;

/** Something off a plan's price, for a code. Its terms are fixed; how long and how often it is offered can change. */
@Entity
@Table(name = "coupons")
@DynamicUpdate
public class Coupon {

    @Id
    private UUID id;

    @Column(nullable = false, updatable = false)
    private String code;

    @Column(nullable = false)
    private String description;

    @Column(name = "percent_bps", updatable = false)
    private Integer percentBps;

    @Column(name = "amount_minor", updatable = false)
    private Long amountMinor;

    @Column(updatable = false)
    private String currency;

    @Column(updatable = false)
    private Integer periods;

    @Column(name = "max_uses")
    private Integer maxUses;

    @Column(name = "valid_until")
    private LocalDate validUntil;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Coupon() {
    }

    /** What a coupon takes off: a share in hundredths of a percent, or an amount of a currency. */
    public record Terms(Integer percentBps, Long amountMinor, String currency, Integer periods) {
    }

    public Coupon(UUID id, String code, Terms terms, Instant now) {
        this.id = id;
        this.code = code;
        this.percentBps = terms.percentBps();
        this.amountMinor = terms.amountMinor();
        this.currency = terms.currency();
        this.periods = terms.periods();
        this.createdAt = now;
    }

    public void offer(String description, Integer maxUses, LocalDate validUntil, boolean active) {
        this.description = description;
        this.maxUses = maxUses;
        this.validUntil = validUntil;
        this.active = active;
    }

    public UUID id() {
        return id;
    }

    public String code() {
        return code;
    }

    public String description() {
        return description;
    }

    public int percentBps() {
        return percentBps == null ? 0 : percentBps;
    }

    public long amountMinor() {
        return amountMinor == null ? 0 : amountMinor;
    }

    public String currency() {
        return currency == null ? "" : currency;
    }

    public Integer periods() {
        return periods;
    }

    public Integer maxUses() {
        return maxUses;
    }

    public LocalDate validUntil() {
        return validUntil;
    }

    public boolean active() {
        return active;
    }

    public Instant createdAt() {
        return createdAt;
    }
}
