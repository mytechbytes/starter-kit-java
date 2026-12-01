package com.mytechbytes.starterkit.billing.dto;

import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

/** What billing shows on screens that are not its own. */
public final class BillingFigures {

    private BillingFigures() {
    }

    /**
     * What happened to payments in one currency: all that was ever received, less what was given back; what is promised
     * and not yet in; and what was given back.
     */
    public record Money(String currency, long receivedMinor, long awaitedMinor, long refundedMinor) {
    }

    /** An invoice found by a search. A draft has no number; administration says it is opened in administration. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record FoundInvoice(UUID id, String number, UUID teamId, String teamName, String status, long totalMinor,
            String currency, boolean administration) {
    }
}
