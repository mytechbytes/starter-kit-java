package com.mytechbytes.starterkit.billing.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Credit of a note put towards an invoice. Released, not removed, when that invoice is cancelled. */
@Entity
@Table(name = "credit_applications")
public class CreditApplication {

    @Id
    private UUID id;

    @Column(name = "credit_note_id", nullable = false, updatable = false)
    private UUID creditNoteId;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "team_id", nullable = false, updatable = false)
    private UUID teamId;

    @Column(name = "amount_minor", nullable = false, updatable = false)
    private long amountMinor;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "released_at")
    private Instant releasedAt;

    protected CreditApplication() {
    }

    public CreditApplication(UUID id, UUID creditNoteId, UUID invoiceId, UUID teamId, long amountMinor, Instant now) {
        this.id = id;
        this.creditNoteId = creditNoteId;
        this.invoiceId = invoiceId;
        this.teamId = teamId;
        this.amountMinor = amountMinor;
        this.createdAt = now;
    }
}
