package com.mytechbytes.starterkit.billing.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.DynamicUpdate;

/**
 * One attempt to take an invoice's money online: a page the payer is sent to, or a charge of a saved card. What the
 * provider says it received is kept here even when it fits no invoice, so that it can be given back.
 */
@Entity
@Table(name = "checkouts")
@DynamicUpdate
public class Checkout {

    public static final String CREATING = "creating";
    public static final String OPEN = "open";
    public static final String PAID = "paid";
    public static final String EXPIRED = "expired";
    public static final String CANCELLED = "cancelled";
    public static final String FAILED = "failed";
    /** Received, and fitting no invoice. */
    public static final String UNAPPLIED = "unapplied";
    public static final String RETURNING = "returning";
    public static final String RETURNED = "returned";

    public static final String LINK = "link";
    public static final String CHARGE = "charge";

    @Id
    private UUID id;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "team_id", nullable = false, updatable = false)
    private UUID teamId;

    @Column(nullable = false, updatable = false)
    private String provider;

    @Column(nullable = false, updatable = false)
    private String kind = LINK;

    @Column(name = "method_id", updatable = false)
    private UUID methodId;

    @Column(nullable = false, updatable = false)
    private int attempt;

    @Column(name = "asked_payment_id", nullable = false)
    private String askedPaymentId = "";

    @Column(nullable = false)
    private String status = CREATING;

    @Column(name = "amount_minor", nullable = false, updatable = false)
    private long amountMinor;

    @Column(nullable = false, updatable = false)
    private String currency;

    /** The provider's name for the page, or for the order of a charge. */
    @Column(name = "link_id")
    private String linkId;

    @Column(nullable = false)
    private String url = "";

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "provider_payment_id")
    private String providerPaymentId;

    @Column(name = "received_minor")
    private Long receivedMinor;

    @Column(name = "received_currency")
    private String receivedCurrency;

    @Column(name = "received_at")
    private Instant receivedAt;

    @Column(nullable = false)
    private String note = "";

    @Column(name = "payment_id")
    private UUID paymentId;

    @Column(name = "started_by", updatable = false)
    private UUID startedBy;

    @Column(name = "cancel_wanted", nullable = false)
    private boolean cancelWanted;

    @Column(name = "checked_at")
    private Instant checkedAt;

    @Column(name = "check_at", nullable = false)
    private Instant checkAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Checkout() {
    }

    /** Whose money, and how much. */
    public record Of(UUID invoiceId, UUID teamId, String provider, long amountMinor, String currency) {
    }

    private Checkout(UUID id, Of of, Instant expiresAt, Instant checkAt, Instant now) {
        this.id = id;
        this.invoiceId = of.invoiceId();
        this.teamId = of.teamId();
        this.provider = of.provider();
        this.amountMinor = of.amountMinor();
        this.currency = of.currency();
        this.expiresAt = expiresAt;
        this.checkAt = checkAt;
        this.createdAt = now;
    }

    /** A page a payer is to be sent to. */
    public static Checkout page(UUID id, Of of, UUID startedBy, Instant expiresAt, Instant checkAt, Instant now) {
        var checkout = new Checkout(id, of, expiresAt, checkAt, now);
        checkout.startedBy = startedBy;
        return checkout;
    }

    /** A charge of a saved card, to be made at {@code at}. */
    public static Checkout charge(UUID id, Of of, UUID methodId, int attempt, Instant expiresAt, Instant at,
            Instant now) {
        var checkout = new Checkout(id, of, expiresAt, at, now);
        checkout.kind = CHARGE;
        checkout.methodId = methodId;
        checkout.attempt = attempt;
        return checkout;
    }

    /** A second payment of the same page: it fits nowhere, and is kept to be given back. */
    public Checkout secondPayment(UUID id, Instant now) {
        var other = new Checkout(id, new Of(invoiceId, teamId, provider, amountMinor, currency), expiresAt, now,
                createdAt);
        other.kind = kind;
        other.methodId = methodId;
        other.attempt = attempt;
        other.askedPaymentId = askedPaymentId;
        other.startedBy = startedBy;
        other.checkedAt = checkedAt;
        other.status = UNAPPLIED;
        return other;
    }

    /** Still waiting for money. */
    public boolean waiting() {
        return CREATING.equals(status) || OPEN.equals(status);
    }

    /** No longer to be paid: the page, if there is one, is to be withdrawn at the provider. */
    public void retire(Instant now) {
        if (CREATING.equals(status)) {
            status = FAILED;
            return;
        }
        status = CANCELLED;
        cancelWanted = linkId != null;
        checkAt = now;
    }

    public void received(String paymentId, long amount, String received, Instant now) {
        providerPaymentId = paymentId;
        receivedMinor = amount;
        receivedCurrency = received;
        receivedAt = now;
    }

    public void paidBy(UUID payment) {
        status = PAID;
        paymentId = payment;
    }

    public void stand(String status) {
        this.status = status;
    }

    public void stand(String status, String note) {
        this.status = status;
        this.note = note;
    }

    public void note(String note) {
        this.note = note;
    }

    public void page(String linkId, String url) {
        this.linkId = linkId;
        this.url = url;
    }

    public void ordered(String orderId) {
        linkId = orderId;
        status = OPEN;
    }

    public void askAgainAt(Instant at) {
        checkAt = at;
    }

    public void checked(Instant at) {
        checkedAt = at;
    }

    public void wantCancelled(boolean wanted) {
        cancelWanted = wanted;
    }

    public void asked(String paymentId) {
        askedPaymentId = paymentId;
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

    public String provider() {
        return provider;
    }

    public String kind() {
        return kind;
    }

    public UUID methodId() {
        return methodId;
    }

    public int attempt() {
        return attempt;
    }

    public String askedPaymentId() {
        return askedPaymentId;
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

    public String linkId() {
        return linkId;
    }

    public String url() {
        return url;
    }

    public Instant expiresAt() {
        return expiresAt;
    }

    public String providerPaymentId() {
        return providerPaymentId;
    }

    public Long receivedMinor() {
        return receivedMinor;
    }

    public String receivedCurrency() {
        return receivedCurrency;
    }

    public Instant receivedAt() {
        return receivedAt;
    }

    public String note() {
        return note;
    }

    public boolean cancelWanted() {
        return cancelWanted;
    }

    public Instant checkedAt() {
        return checkedAt;
    }

    public Instant createdAt() {
        return createdAt;
    }
}
