package com.mytechbytes.starterkit.billing.dto;

import java.util.UUID;

/** A billing list's conditions; a null leaves one out. */
public record BillingFilter(UUID teamId, UUID invoiceId, UUID paymentId, boolean issuedOnly, String status,
        String kind, String search) {
}
