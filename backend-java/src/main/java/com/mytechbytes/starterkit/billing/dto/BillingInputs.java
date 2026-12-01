package com.mytechbytes.starterkit.billing.dto;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What the billing addresses are sent. */
public final class BillingInputs {

    private BillingInputs() {
    }

    public record Plan(String code, String name, String description, long priceMinor, String currency, String interval,
            List<String> features, Map<String, Integer> limits, int trialDays, boolean active) {
    }

    public record Subscribe(UUID teamId, UUID planId, String startsOn, String couponCode, boolean withoutTrial) {
    }

    public record Coupon(String code, String description, int percentBps, long amountMinor, String currency,
            Integer periods, Integer maxUses, String validUntil, boolean active) {
    }

    /** Who a team's invoices are made out to. */
    public record Details(String legalName, String address, String country, String state, String taxId) {

        public Details {
            legalName = legalName == null ? "" : legalName;
            address = address == null ? "" : address;
            country = country == null ? "" : country;
            state = state == null ? "" : state;
            taxId = taxId == null ? "" : taxId;
        }
    }

    public record Mandate(String contact, long maxAmountMinor) {
    }

    public record Line(String description, int quantity, long unitAmountMinor) {
    }

    public record Draft(UUID teamId, String currency, List<Line> items, Integer taxRateBps, String taxLabel,
            String dueOn, String notes) {
    }

    public record Payment(long amountMinor, String currency, String paidOn, String reference, String notes,
            String status, UUID idempotencyKey) {
    }

    public record Refund(long amountMinor, String paidOn, String reference, String notes, UUID idempotencyKey) {
    }

    public record Reason(String reason) {
    }

    public record Settle(String status) {
    }

    public record TaxRule(String label, int rateBps, String mode, String sac, String exportNote) {
    }

    public record Settings(String currency, int dueDays, TaxRule tax, com.mytechbytes.starterkit.billing.dto.Party seller,
            Map<String, Integer> freeLimits) {
    }
}
