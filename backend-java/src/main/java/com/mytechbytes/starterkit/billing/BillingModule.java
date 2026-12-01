package com.mytechbytes.starterkit.billing;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.mytechbytes.starterkit.audit.service.RecordedActions;
import com.mytechbytes.starterkit.common.modules.InstalledModule;
import com.mytechbytes.starterkit.teams.service.TeamPrograms;
import org.springframework.stereotype.Component;

/** Plans, invoices and payments. */
@Component
public class BillingModule implements InstalledModule, RecordedActions, TeamPrograms {

    /** The feature that switches billing off. */
    public static final String FLAG = "billing";

    private static final String PLAN = "team:billing.subscription.read";
    private static final String INVOICES = "team:billing.invoice.read";
    private static final String PAYMENTS = "team:billing.payment.read";

    @Override
    public String name() {
        return "billing";
    }

    @Override
    public Optional<String> permissionGroup() {
        return Optional.of("Billing");
    }

    @Override
    public List<Feature> features() {
        return List.of(new Feature(FLAG, "Billing",
                "Plans, invoices and payments, for teams and administrators. While off, nothing new is billed."));
    }

    @Override
    public List<String> auditCategories() {
        return List.of("billing");
    }

    @Override
    public Set<String> fromOutside() {
        // A payment provider's news of money, which proves itself by its signature.
        return Set.of("/api/v1/billing/razorpay/callback");
    }

    @Override
    public List<TeamEvent> events() {
        return List.of(new TeamEvent("billing.subscription_started", PLAN),
                new TeamEvent("billing.subscription_cancelled", PLAN),
                new TeamEvent("billing.invoice_issued", INVOICES),
                new TeamEvent("billing.invoice_cancelled", INVOICES),
                new TeamEvent("billing.payment_recorded", PAYMENTS),
                new TeamEvent("billing.payment_received", PAYMENTS),
                new TeamEvent("billing.payment_failed", PAYMENTS),
                new TeamEvent("billing.payment_refunded", PAYMENTS),
                new TeamEvent("billing.payment_cancelled", PAYMENTS));
    }

    @Override
    public List<String> details() {
        return List.of("number", "invoice", "totalMinor", "amountMinor", "priceMinor", "currency", "status", "plan",
                "refunds");
    }

    @Override
    public List<String> keyPermissions() {
        return List.of(PLAN, INVOICES, PAYMENTS);
    }

    @Override
    public Map<String, String> said() {
        return Map.ofEntries(
                Map.entry("billing.settings_changed", "changed how invoices are made"),
                Map.entry("billing.plan_created", "added a plan"),
                Map.entry("billing.plan_updated", "changed a plan"),
                Map.entry("billing.subscription_started", "put a team on a plan"),
                Map.entry("billing.subscription_cancelled", "ended a team\u2019s plan"),
                Map.entry("billing.invoice_created", "drafted an invoice"),
                Map.entry("billing.invoice_updated", "changed a draft invoice"),
                Map.entry("billing.invoice_issued", "issued an invoice"),
                Map.entry("billing.invoice_cancelled", "cancelled an invoice"),
                Map.entry("billing.payment_recorded", "recorded a payment"),
                Map.entry("billing.payment_received", "marked a payment as received"),
                Map.entry("billing.payment_failed", "marked a payment as failed"),
                Map.entry("billing.payment_cancelled", "cancelled a record of payment"),
                Map.entry("billing.payment_refunded", "recorded a refund"),
                Map.entry("billing.coupon_created", "added a coupon"),
                Map.entry("billing.coupon_updated", "changed a coupon"),
                Map.entry("billing.credit_note_issued", "issued a credit note"),
                Map.entry("billing.credit_applied", "used credit on an invoice"),
                Map.entry("billing.details_updated", "changed billing details"),
                Map.entry("billing.autopay_started", "began setting up automatic payment"),
                Map.entry("billing.autopay_on", "turned on automatic payment"),
                Map.entry("billing.autopay_removed", "stopped automatic payment"),
                Map.entry("billing.autopay_failed", "found a saved card unusable"),
                Map.entry("billing.charge_failed", "could not charge a saved card"),
                Map.entry("billing.checkout_started", "started an online payment"),
                Map.entry("billing.payment_unapplied", "set aside money that fits no invoice"),
                Map.entry("billing.payment_return_requested", "asked to give money back"),
                Map.entry("billing.payment_returned", "gave money back"),
                Map.entry("billing.refund_requested", "asked for a refund"),
                Map.entry("billing.refund_failed", "found that a refund failed"));
    }
}
