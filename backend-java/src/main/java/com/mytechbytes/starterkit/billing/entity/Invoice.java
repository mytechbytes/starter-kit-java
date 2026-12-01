package com.mytechbytes.starterkit.billing.entity;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * What a team is asked to pay. Once issued, what it says is fixed: only the money paid and given back moves, and its
 * standing with it. The database holds to that too.
 */
@Entity
@Table(name = "invoices")
@DynamicUpdate
public class Invoice {

    public static final String DRAFT = "draft";
    public static final String PENDING = "pending";
    public static final String PARTLY_PAID = "partially_paid";
    public static final String PAID = "paid";
    public static final String REFUNDED = "refunded";
    public static final String CANCELLED = "cancelled";

    @Id
    private UUID id;

    private String number;

    @Column(name = "team_id", nullable = false, updatable = false)
    private UUID teamId;

    @Column(name = "subscription_id", updatable = false)
    private UUID subscriptionId;

    @Column(name = "period_start", updatable = false)
    private LocalDate periodStart;

    @Column(name = "period_end", updatable = false)
    private LocalDate periodEnd;

    @Column(nullable = false)
    private String status = DRAFT;

    @Column(nullable = false)
    private String currency;

    @Column(name = "subtotal_minor", nullable = false)
    private long subtotalMinor;

    @Column(name = "tax_label", nullable = false)
    private String taxLabel = "";

    @Column(name = "tax_rate_bps", nullable = false)
    private int taxRateBps;

    @Column(name = "tax_minor", nullable = false)
    private long taxMinor;

    @Column(name = "total_minor", nullable = false)
    private long totalMinor;

    @Column(name = "paid_minor", nullable = false)
    private long paidMinor;

    @Column(name = "refunded_minor", nullable = false)
    private long refundedMinor;

    @Column(name = "issued_at")
    private Instant issuedAt;

    @Column(name = "due_on")
    private LocalDate dueOn;

    /** Who it is billed to and by, as they were when it was issued, in JSON. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "billed_to", nullable = false)
    private String billedTo = "{}";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "billed_from", nullable = false)
    private String billedFrom = "{}";

    @Column(nullable = false)
    private String notes = "";

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "overdue_told_at")
    private Instant overdueToldAt;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "discount_minor", nullable = false)
    private long discountMinor;

    @Column(name = "discount_label", nullable = false)
    private String discountLabel = "";

    /** What is no longer owed, or was paid with the team's credit. */
    @Column(name = "credited_minor", nullable = false)
    private long creditedMinor;

    /** Money paid that has since become the team's credit. */
    @Column(name = "converted_minor", nullable = false)
    private long convertedMinor;

    /** The parts the tax is made of, where it has parts, in JSON. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "tax_lines", nullable = false)
    private String taxLines = "[]";

    @Column(name = "place_of_supply", nullable = false)
    private String placeOfSupply = "";

    @Column(name = "tax_code", nullable = false)
    private String taxCode = "";

    @Column(name = "tax_note", nullable = false)
    private String taxNote = "";

    /** The tax on an invoice, and what it says about it. {@code lines} is JSON. */
    public record Assessment(String label, int rateBps, long minor, String lines, String place, String code,
            String note) {
    }

    protected Invoice() {
    }

    public Invoice(UUID id, UUID teamId, UUID createdBy, Instant now) {
        this.id = id;
        this.teamId = teamId;
        this.createdBy = createdBy;
        this.createdAt = now;
    }

    /** The invoice for a subscription's period. */
    public void covers(UUID subscriptionId, LocalDate start, LocalDate end) {
        this.subscriptionId = subscriptionId;
        this.periodStart = start;
        this.periodEnd = end;
    }

    /** Writes what a draft says. */
    public void write(String currency, long subtotalMinor, long discountMinor, String discountLabel,
            Assessment tax, LocalDate dueOn, String notes) {
        this.currency = currency;
        this.subtotalMinor = subtotalMinor;
        this.discountMinor = discountMinor;
        this.discountLabel = discountLabel;
        this.dueOn = dueOn;
        this.notes = notes;
        assess(tax);
    }

    public void assess(Assessment tax) {
        taxLabel = tax.label();
        taxRateBps = tax.rateBps();
        taxMinor = tax.minor();
        taxLines = tax.lines();
        placeOfSupply = tax.place();
        taxCode = tax.code();
        taxNote = tax.note();
        totalMinor = subtotalMinor - discountMinor + taxMinor;
    }

    /** Credit has been put towards it, or part of it taken back: records both figures. */
    public void credit(long credited, long converted) {
        creditedMinor = credited;
        convertedMinor = converted;
        settle();
    }

    public void issue(String number, Instant now, LocalDate dueOn, String billedTo, String billedFrom) {
        this.number = number;
        this.issuedAt = now;
        this.dueOn = dueOn;
        this.billedTo = billedTo;
        this.billedFrom = billedFrom;
        settle();
    }

    /** Money has moved: records what is paid and given back, and where the invoice then stands. */
    public void move(long paid, long refunded) {
        paidMinor = paid;
        refundedMinor = refunded;
        settle();
    }

    private void settle() {
        status = standing(totalMinor, paidMinor, refundedMinor, creditedMinor);
    }

    static String standing(long total, long paid, long refunded, long credited) {
        if (paid + credited < total) {
            return paid + credited == 0 ? PENDING : PARTLY_PAID;
        }
        return paid > 0 && refunded == paid ? REFUNDED : PAID;
    }

    public void cancel(Instant now) {
        status = CANCELLED;
        cancelledAt = now;
    }

    /** What is still owed. */
    public long outstanding() {
        return PENDING.equals(status) || PARTLY_PAID.equals(status) ? totalMinor - paidMinor - creditedMinor : 0;
    }

    public UUID subscriptionId() {
        return subscriptionId;
    }

    public long discountMinor() {
        return discountMinor;
    }

    public String discountLabel() {
        return discountLabel;
    }

    public long creditedMinor() {
        return creditedMinor;
    }

    public long convertedMinor() {
        return convertedMinor;
    }

    public String taxLines() {
        return taxLines;
    }

    public String placeOfSupply() {
        return placeOfSupply;
    }

    public String taxCode() {
        return taxCode;
    }

    public String taxNote() {
        return taxNote;
    }

    public boolean overdue(LocalDate today) {
        return outstanding() > 0 && dueOn != null && dueOn.isBefore(today);
    }

    public boolean toldOverdue() {
        return overdueToldAt != null;
    }

    public void toldOverdue(Instant now) {
        overdueToldAt = now;
    }

    public UUID id() {
        return id;
    }

    public String number() {
        return number;
    }

    public UUID teamId() {
        return teamId;
    }

    public String status() {
        return status;
    }

    public String currency() {
        return currency;
    }

    public long subtotalMinor() {
        return subtotalMinor;
    }

    public String taxLabel() {
        return taxLabel;
    }

    public int taxRateBps() {
        return taxRateBps;
    }

    public long taxMinor() {
        return taxMinor;
    }

    public long totalMinor() {
        return totalMinor;
    }

    public long paidMinor() {
        return paidMinor;
    }

    public long refundedMinor() {
        return refundedMinor;
    }

    public Instant issuedAt() {
        return issuedAt;
    }

    public LocalDate dueOn() {
        return dueOn;
    }

    public LocalDate periodStart() {
        return periodStart;
    }

    public LocalDate periodEnd() {
        return periodEnd;
    }

    public String billedTo() {
        return billedTo;
    }

    public String billedFrom() {
        return billedFrom;
    }

    public String notes() {
        return notes;
    }

    public Instant createdAt() {
        return createdAt;
    }
}
