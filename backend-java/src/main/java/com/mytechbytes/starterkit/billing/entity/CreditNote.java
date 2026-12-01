package com.mytechbytes.starterkit.billing.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Takes back part of an issued invoice, which itself stays as it is. A note is never changed or removed. */
@Entity
@Immutable
@Table(name = "credit_notes")
public class CreditNote {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String number;

    @Column(name = "team_id", nullable = false)
    private UUID teamId;

    @Column(name = "invoice_id", nullable = false)
    private UUID invoiceId;

    @Column(nullable = false)
    private String currency;

    @Column(name = "subtotal_minor", nullable = false)
    private long subtotalMinor;

    @Column(name = "tax_label", nullable = false)
    private String taxLabel;

    @Column(name = "tax_rate_bps", nullable = false)
    private int taxRateBps;

    @Column(name = "tax_minor", nullable = false)
    private long taxMinor;

    @Column(name = "total_minor", nullable = false)
    private long totalMinor;

    /** The part that is simply no longer owed. */
    @Column(name = "forgiven_minor", nullable = false)
    private long forgivenMinor;

    /** The part that had been paid, and is now the team's to spend. */
    @Column(name = "balance_minor", nullable = false)
    private long balanceMinor;

    @Column(nullable = false)
    private String reason;

    @Column(name = "issued_at", nullable = false)
    private Instant issuedAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "billed_to", nullable = false)
    private String billedTo;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "billed_from", nullable = false)
    private String billedFrom;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "tax_lines", nullable = false)
    private String taxLines;

    @Column(name = "place_of_supply", nullable = false)
    private String placeOfSupply;

    @Column(name = "tax_code", nullable = false)
    private String taxCode;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected CreditNote() {
    }

    /** What a new note says. */
    public record Facts(String number, UUID teamId, UUID invoiceId, String currency, long subtotalMinor,
            String taxLabel, int taxRateBps, long taxMinor, long totalMinor, long forgivenMinor, String reason,
            String billedTo, String billedFrom, String taxLines, String placeOfSupply, String taxCode) {
    }

    public CreditNote(UUID id, Facts facts, UUID createdBy, Instant now) {
        this.id = id;
        this.number = facts.number();
        this.teamId = facts.teamId();
        this.invoiceId = facts.invoiceId();
        this.currency = facts.currency();
        this.subtotalMinor = facts.subtotalMinor();
        this.taxLabel = facts.taxLabel();
        this.taxRateBps = facts.taxRateBps();
        this.taxMinor = facts.taxMinor();
        this.totalMinor = facts.totalMinor();
        this.forgivenMinor = facts.forgivenMinor();
        this.balanceMinor = facts.totalMinor() - facts.forgivenMinor();
        this.reason = facts.reason();
        this.billedTo = facts.billedTo();
        this.billedFrom = facts.billedFrom();
        this.taxLines = facts.taxLines();
        this.placeOfSupply = facts.placeOfSupply();
        this.taxCode = facts.taxCode();
        this.issuedAt = now;
        this.createdAt = now;
        this.createdBy = createdBy;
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

    public UUID invoiceId() {
        return invoiceId;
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

    public long forgivenMinor() {
        return forgivenMinor;
    }

    public long balanceMinor() {
        return balanceMinor;
    }

    public String reason() {
        return reason;
    }

    public Instant issuedAt() {
        return issuedAt;
    }

    public String billedTo() {
        return billedTo;
    }

    public String billedFrom() {
        return billedFrom;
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
}
