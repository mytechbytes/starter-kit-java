package com.mytechbytes.starterkit.billing.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Who a team's invoices are made out to. */
@Entity
@Table(name = "team_billing_details")
public class BillingDetails {

    @Id
    @Column(name = "team_id")
    private UUID teamId;

    @Column(name = "legal_name", nullable = false)
    private String legalName = "";

    @Column(nullable = false)
    private String address = "";

    @Column(nullable = false)
    private String country = "";

    @Column(name = "state_code", nullable = false)
    private String stateCode = "";

    @Column(name = "tax_id", nullable = false)
    private String taxId = "";

    @Column(name = "updated_by")
    private UUID updatedBy;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected BillingDetails() {
    }

    public BillingDetails(UUID teamId) {
        this.teamId = teamId;
    }

    public void write(String legalName, String address, String country, String stateCode, String taxId, UUID by,
            Instant now) {
        this.legalName = legalName;
        this.address = address;
        this.country = country;
        this.stateCode = stateCode;
        this.taxId = taxId;
        this.updatedBy = by;
        this.updatedAt = now;
    }

    public String legalName() {
        return legalName;
    }

    public String address() {
        return address;
    }

    public String country() {
        return country;
    }

    public String stateCode() {
        return stateCode;
    }

    public String taxId() {
        return taxId;
    }
}
