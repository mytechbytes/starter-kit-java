package com.mytechbytes.starterkit.billing.entity;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One line of an invoice. */
@Entity
@Table(name = "invoice_items")
public class InvoiceItem {

    @Id
    private UUID id;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(nullable = false)
    private int position;

    @Column(nullable = false)
    private String description;

    @Column(nullable = false)
    private int quantity;

    @Column(name = "unit_amount_minor", nullable = false)
    private long unitAmountMinor;

    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;

    protected InvoiceItem() {
    }

    public InvoiceItem(UUID id, UUID invoiceId, int position, String description, int quantity, long unitAmountMinor) {
        this.id = id;
        this.invoiceId = invoiceId;
        this.position = position;
        this.description = description;
        this.quantity = quantity;
        this.unitAmountMinor = unitAmountMinor;
        this.amountMinor = quantity * unitAmountMinor;
    }

    public String description() {
        return description;
    }

    public int quantity() {
        return quantity;
    }

    public long unitAmountMinor() {
        return unitAmountMinor;
    }

    public long amountMinor() {
        return amountMinor;
    }
}
