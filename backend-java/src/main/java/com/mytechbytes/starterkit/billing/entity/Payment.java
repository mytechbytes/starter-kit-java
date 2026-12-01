package com.mytechbytes.starterkit.billing.entity;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.DynamicUpdate;

/**
 * Money received against an invoice, or given back from such a payment. What it records never changes; only its
 * standing does, and a record that no longer counts stays so. Records are never removed.
 */
@Entity
@Table(name = "payments")
@DynamicUpdate
public class Payment {

    public static final String PAYMENT = "payment";
    public static final String REFUND = "refund";

    /** Promised, not yet received. */
    public static final String PENDING = "pending";
    public static final String PAID = "paid";
    public static final String FAILED = "failed";
    /** All of it given back. */
    public static final String REFUNDED = "refunded";
    public static final String CANCELLED = "cancelled";

    @Id
    private UUID id;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "team_id", nullable = false, updatable = false)
    private UUID teamId;

    @Column(nullable = false, updatable = false)
    private String kind;

    @Column(name = "refunds_payment_id", updatable = false)
    private UUID refundsPaymentId;

    @Column(nullable = false, updatable = false)
    private String provider;

    @Column(nullable = false)
    private String status;

    @Column(name = "amount_minor", nullable = false, updatable = false)
    private long amountMinor;

    @Column(nullable = false, updatable = false)
    private String currency;

    @Column(nullable = false)
    private String reference;

    @Column(name = "paid_on", nullable = false)
    private LocalDate paidOn;

    @Column(nullable = false)
    private String notes;

    @Column(name = "cancel_reason", nullable = false)
    private String cancelReason = "";

    @Column(name = "recorded_by", updatable = false)
    private UUID recordedBy;

    @Column(name = "idempotency_key", nullable = false, updatable = false)
    private UUID idempotencyKey;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** When the worker is to ask about a refund again. */
    @Column(name = "check_at")
    private Instant checkAt;

    protected Payment() {
    }

    /** Sets when to ask again, and the provider's name for the record once it has one. */
    public void askAgain(Instant at, String providerReference) {
        checkAt = at;
        if (providerReference != null && !providerReference.isEmpty()) {
            reference = providerReference;
        }
    }

    public void failed(String reason) {
        status = FAILED;
        cancelReason = reason;
    }

    /** What a new record says. */
    public record Facts(UUID invoiceId, UUID teamId, String kind, UUID refundsPaymentId, String provider,
            String status, long amountMinor, String currency, String reference, LocalDate paidOn, String notes,
            UUID idempotencyKey) {
    }

    public Payment(UUID id, Facts facts, UUID recordedBy, Instant now) {
        this.id = id;
        this.invoiceId = facts.invoiceId();
        this.teamId = facts.teamId();
        this.kind = facts.kind();
        this.refundsPaymentId = facts.refundsPaymentId();
        this.provider = facts.provider();
        this.status = facts.status();
        this.amountMinor = facts.amountMinor();
        this.currency = facts.currency();
        this.reference = facts.reference();
        this.paidOn = facts.paidOn();
        this.notes = facts.notes();
        this.idempotencyKey = facts.idempotencyKey();
        this.recordedBy = recordedBy;
        this.createdAt = now;
    }

    public void stand(String status) {
        this.status = status;
    }

    public void cancel(String reason) {
        status = CANCELLED;
        cancelReason = reason;
    }

    public UUID id() {
        return id;
    }

    public UUID invoiceId() {
        return invoiceId;
    }

    public UUID teamId() {
        return teamId;
    }

    public String kind() {
        return kind;
    }

    public UUID refundsPaymentId() {
        return refundsPaymentId;
    }

    public String provider() {
        return provider;
    }

    public String status() {
        return status;
    }

    public long amountMinor() {
        return amountMinor;
    }

    public String currency() {
        return currency;
    }

    public String reference() {
        return reference;
    }

    public LocalDate paidOn() {
        return paidOn;
    }

    public String notes() {
        return notes;
    }

    public String cancelReason() {
        return cancelReason;
    }

    public Instant createdAt() {
        return createdAt;
    }
}
