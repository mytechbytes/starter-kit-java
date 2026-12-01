package com.mytechbytes.starterkit.billing.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

/** What the billing addresses answer. Amounts are whole numbers of a currency's smallest unit. */
public final class BillingViews {

    private BillingViews() {
    }

    public record Currency(String code, String name, int digits) {
    }

    public record Currencies(List<Currency> items) {
    }

    public record Plan(UUID id, String code, String name, String description, long priceMinor, String currency,
            String interval, List<String> features, Map<String, Integer> limits, int trialDays, boolean active,
            long subscribers) {
    }

    public record Plans(List<Plan> items) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Subscription(UUID id, UUID teamId, String teamName, UUID planId, String planName, String status,
            long priceMinor, String currency, String interval, LocalDate startedOn, LocalDate periodStart,
            LocalDate periodEnd, Instant cancelledAt, LocalDate trialEndsOn, String couponCode, int discountBps,
            long discountMinor, Integer discountLeft) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Invoice(UUID id, String number, UUID teamId, String teamName, String status, boolean overdue,
            String currency, long subtotalMinor, long discountMinor, String discountLabel, String taxLabel,
            int taxRateBps, long taxMinor, long totalMinor, long paidMinor, long refundedMinor, long pendingMinor,
            long creditedMinor, long outstandingMinor, Instant issuedAt, LocalDate dueOn, LocalDate periodStart,
            LocalDate periodEnd, Instant createdAt) {
    }

    public record Item(String description, int quantity, long unitAmountMinor, long amountMinor) {
    }

    public record TaxLine(String label, int rateBps, long minor) {
    }

    public record CreditNote(UUID id, String number, long totalMinor, long taxMinor, long forgivenMinor,
            long balanceMinor, String currency, String reason, Instant issuedAt) {
    }

    public record Application(String creditNoteNumber, long amountMinor) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record InvoiceDetail(@JsonUnwrapped Invoice invoice, String notes, Party billedTo, Party billedFrom,
            List<Item> items, List<Payment> payments, boolean payable, List<TaxLine> taxLines, String placeOfSupply,
            String taxCode, String taxNote, List<CreditNote> creditNotes, List<Application> appliedCredit) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Payment(UUID id, UUID invoiceId, String invoiceNumber, UUID teamId, String teamName, String kind,
            UUID refundsPaymentId, String provider, String status, long amountMinor, long refundedMinor,
            String currency, String reference, LocalDate paidOn, String notes, String cancelReason, String recordedBy,
            Instant createdAt) {
    }

    public record Balance(String currency, long outstandingMinor, long overdueMinor, long receivedMinor) {
    }

    public record Summary(List<Balance> balances) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Usage(String what, long used, Integer limit) {
    }

    public record Credit(String currency, long amountMinor) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record TeamSummary(Subscription subscription, List<Balance> balances, List<Usage> usage,
            List<Credit> credit) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Customer(UUID id, String name, String ownerName, String planName, UUID subscriptionId) {
    }

    public record State(String code, String name) {
    }

    public record States(List<State> items) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Coupon(UUID id, String code, String description, int percentBps, long amountMinor, String currency,
            Integer periods, Integer maxUses, LocalDate validUntil, boolean active, long uses, Instant createdAt) {
    }

    public record Coupons(List<Coupon> items) {
    }

    /** A card as shown; {@code url} is the page to save it on, while that is being done. */
    public record Method(String status, String label, long maxAmountMinor, String currency, String url, String note) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Autopay(boolean available, Method active, Method waiting) {
    }

    public record Page(String url) {
    }

    public record Started(UUID checkoutId, String url) {
    }

    public record Checkout(UUID id, UUID invoiceId, String status, long amountMinor, String currency) {
    }

    public record Unapplied(UUID id, UUID invoiceId, String invoiceNumber, UUID teamId, String teamName,
            String status, long amountMinor, String currency, String provider, String providerPaymentId, String note,
            Instant receivedAt) {
    }

    public record UnappliedList(List<Unapplied> items) {
    }

    /** A credit note with all that its document says. */
    public record Note(CreditNote note, String invoiceNumber, long subtotalMinor, String taxLabel, int taxRateBps,
            List<TaxLine> taxLines, String placeOfSupply, String taxCode, Party billedTo, Party billedFrom) {
    }

    /** {@code provider} is empty where none is set up. */
    public record Online(String provider, String callbackUrl) {
    }

    public record Settings(String currency, int dueDays, BillingInputs.TaxRule tax, Party seller,
            Map<String, Integer> freeLimits, Online online) {
    }
}
