package com.mytechbytes.starterkit.billing.entity;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.DynamicUpdate;

/** A team on a plan, at the price agreed when it began. A team has one running at most. */
@Entity
@Table(name = "subscriptions")
@DynamicUpdate
public class Subscription {

    public static final String ACTIVE = "active";
    public static final String CANCELLED = "cancelled";

    @Id
    private UUID id;

    @Column(name = "team_id", nullable = false, updatable = false)
    private UUID teamId;

    @Column(name = "plan_id", nullable = false, updatable = false)
    private UUID planId;

    @Column(nullable = false)
    private String status = ACTIVE;

    @Column(name = "price_minor", nullable = false, updatable = false)
    private long priceMinor;

    @Column(nullable = false, updatable = false)
    private String currency;

    @Column(name = "interval", nullable = false, updatable = false)
    private String interval;

    @Column(name = "started_on", nullable = false, updatable = false)
    private LocalDate startedOn;

    @Column(name = "period_start", nullable = false)
    private LocalDate periodStart;

    /** The first day after the current period; empty for a plan paid once. */
    @Column(name = "period_end")
    private LocalDate periodEnd;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** The first day billed, where the plan began with a free trial. */
    @Column(name = "trial_ends_on", updatable = false)
    private LocalDate trialEndsOn;

    @Column(name = "trial_told_at")
    private Instant trialToldAt;

    @Column(name = "coupon_id", updatable = false)
    private UUID couponId;

    @Column(name = "coupon_code", nullable = false, updatable = false)
    private String couponCode = "";

    /** What the coupon takes off, as agreed when it was used. */
    @Column(name = "discount_bps", updatable = false)
    private Integer discountBps;

    @Column(name = "discount_minor", updatable = false)
    private Long discountMinor;

    /** How many more invoices get it; empty for every one. */
    @Column(name = "discount_left")
    private Integer discountLeft;

    protected Subscription() {
    }

    public Subscription(UUID id, UUID teamId, Plan plan, LocalDate start, LocalDate end, UUID createdBy, Instant now) {
        this.id = id;
        this.teamId = teamId;
        this.planId = plan.id();
        this.priceMinor = plan.priceMinor();
        this.currency = plan.currency();
        this.interval = plan.interval();
        this.startedOn = start;
        this.periodStart = start;
        this.periodEnd = end;
        this.createdBy = createdBy;
        this.createdAt = now;
    }

    /** Begins with a free trial: nothing is billed until it ends, and periods count from then. */
    public void trial(LocalDate ends) {
        trialEndsOn = ends;
        startedOn = ends;
        periodEnd = ends;
    }

    public void discountBy(Coupon coupon) {
        couponId = coupon.id();
        couponCode = coupon.code();
        discountBps = coupon.percentBps() == 0 ? null : coupon.percentBps();
        discountMinor = coupon.amountMinor() == 0 ? null : coupon.amountMinor();
        discountLeft = coupon.periods();
    }

    public void discounted() {
        if (discountLeft != null) {
            discountLeft--;
        }
    }

    public boolean inTrial(LocalDate today) {
        return trialEndsOn != null && trialEndsOn.isAfter(today);
    }

    public boolean toldOfTrial() {
        return trialToldAt != null;
    }

    public void toldOfTrial(Instant now) {
        trialToldAt = now;
    }

    public LocalDate trialEndsOn() {
        return trialEndsOn;
    }

    public String couponCode() {
        return couponCode;
    }

    public int discountBps() {
        return discountBps == null ? 0 : discountBps;
    }

    public long discountMinor() {
        return discountMinor == null ? 0 : discountMinor;
    }

    public Integer discountLeft() {
        return discountLeft;
    }

    public void cancel(Instant now) {
        status = CANCELLED;
        cancelledAt = now;
    }

    public void moveTo(LocalDate start, LocalDate end) {
        periodStart = start;
        periodEnd = end;
    }

    public boolean running() {
        return ACTIVE.equals(status);
    }

    public UUID id() {
        return id;
    }

    public UUID teamId() {
        return teamId;
    }

    public UUID planId() {
        return planId;
    }

    public String status() {
        return status;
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

    public LocalDate startedOn() {
        return startedOn;
    }

    public LocalDate periodStart() {
        return periodStart;
    }

    public LocalDate periodEnd() {
        return periodEnd;
    }

    public Instant cancelledAt() {
        return cancelledAt;
    }
}
