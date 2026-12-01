package com.mytechbytes.starterkit.billing.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.DynamicUpdate;

/**
 * A card a team has saved at the provider to be charged for its plan. The application keeps the provider's names for
 * it and never the card's number.
 */
@Entity
@Table(name = "payment_methods")
@DynamicUpdate
public class PaymentMethod {

    public static final String CREATING = "creating";
    public static final String PENDING = "pending";
    public static final String ACTIVE = "active";
    public static final String REMOVING = "removing";
    public static final String FAILED = "failed";
    public static final String REMOVED = "removed";

    @Id
    private UUID id;

    @Column(name = "team_id", nullable = false, updatable = false)
    private UUID teamId;

    @Column(nullable = false, updatable = false)
    private String provider;

    @Column(nullable = false)
    private String status = CREATING;

    @Column(name = "link_id")
    private String linkId;

    @Column(nullable = false)
    private String url = "";

    @Column(name = "customer_id", nullable = false)
    private String customerId = "";

    @Column(name = "token_id", nullable = false)
    private String cardId = "";

    @Column(nullable = false)
    private String label = "";

    @Column(name = "max_amount_minor", nullable = false, updatable = false)
    private long maxMinor;

    @Column(nullable = false, updatable = false)
    private String currency;

    @Column(name = "payer_name", nullable = false, updatable = false)
    private String payerName;

    @Column(name = "payer_email", nullable = false, updatable = false)
    private String payerEmail;

    @Column(nullable = false, updatable = false)
    private String contact;

    /** The small payment that proved the card, and whether it has been given back. */
    @Column(name = "proof_payment_id", nullable = false)
    private String proofId = "";

    @Column(name = "proof_returned", nullable = false)
    private boolean proofReturned;

    @Column(nullable = false)
    private String note = "";

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "started_by", updatable = false)
    private UUID startedBy;

    @Column(name = "checked_at")
    private Instant checkedAt;

    @Column(name = "check_at")
    private Instant checkAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected PaymentMethod() {
    }

    /** Who is saving a card, and the most it may be charged at once. */
    public record Request(UUID teamId, String provider, long maxMinor, String currency, String payerName,
            String payerEmail, String contact, UUID startedBy) {
    }

    public PaymentMethod(UUID id, Request request, Instant expiresAt, Instant checkAt, Instant now) {
        this.id = id;
        this.teamId = request.teamId();
        this.provider = request.provider();
        this.maxMinor = request.maxMinor();
        this.currency = request.currency();
        this.payerName = request.payerName();
        this.payerEmail = request.payerEmail();
        this.contact = request.contact();
        this.startedBy = request.startedBy();
        this.expiresAt = expiresAt;
        this.checkAt = checkAt;
        this.createdAt = now;
    }

    public boolean waiting() {
        return CREATING.equals(status) || PENDING.equals(status);
    }

    /** No longer wanted: what the provider holds is to be removed there. */
    public void discard(Instant now) {
        var held = ACTIVE.equals(status) || PENDING.equals(status) && linkId != null;
        status = held ? REMOVING : REMOVED;
        url = "";
        checkAt = held ? now : null;
    }

    public void made(String linkId, String url, String customerId, Instant next) {
        this.status = PENDING;
        this.linkId = linkId;
        this.url = url;
        this.customerId = customerId;
        this.checkAt = next;
    }

    public void fail(String why) {
        status = FAILED;
        note = why;
        checkAt = null;
    }

    public void proved(String cardId, String proofId, String label, Instant now) {
        this.cardId = cardId;
        this.proofId = proofId;
        this.label = label;
        this.checkedAt = now;
    }

    public void activate(Instant next) {
        status = ACTIVE;
        url = "";
        checkAt = next;
    }

    public void replaced(Instant now) {
        status = REMOVING;
        checkAt = now;
    }

    public void proofGivenBack() {
        proofReturned = true;
    }

    public void removed(String cardId, String proofId, boolean proofReturned) {
        this.cardId = cardId;
        this.proofId = proofId;
        this.proofReturned = proofReturned;
        this.status = REMOVED;
        this.checkAt = null;
    }

    public void checkAgain(Instant checked, Instant next) {
        checkedAt = checked;
        checkAt = next;
    }

    public void checkAt(Instant next) {
        checkAt = next;
    }

    public UUID id() {
        return id;
    }

    public UUID teamId() {
        return teamId;
    }

    public String provider() {
        return provider;
    }

    public String status() {
        return status;
    }

    public String linkId() {
        return linkId;
    }

    public String url() {
        return url;
    }

    public String customerId() {
        return customerId;
    }

    public String cardId() {
        return cardId;
    }

    public String label() {
        return label;
    }

    public long maxMinor() {
        return maxMinor;
    }

    public String currency() {
        return currency;
    }

    public String payerName() {
        return payerName;
    }

    public String payerEmail() {
        return payerEmail;
    }

    public String contact() {
        return contact;
    }

    public String proofId() {
        return proofId;
    }

    public boolean proofReturned() {
        return proofReturned;
    }

    public String note() {
        return note;
    }

    public Instant expiresAt() {
        return expiresAt;
    }

    public Instant checkedAt() {
        return checkedAt;
    }

    public Instant createdAt() {
        return createdAt;
    }
}
