package com.mytechbytes.starterkit.billing.dto;

import com.mytechbytes.starterkit.notifications.dto.Reason;

/**
 * Why billing tells someone something. Each is described, with its wording, in the module's resources,
 * notifications/events.yaml.
 */
public enum BillingEvent implements Reason {
    SUBSCRIPTION_STARTED("billing.subscription_started"),
    SUBSCRIPTION_ENDED("billing.subscription_ended"),
    INVOICE_ISSUED("billing.invoice_issued"),
    INVOICE_OVERDUE("billing.invoice_overdue"),
    INVOICE_CANCELLED("billing.invoice_cancelled"),
    PAYMENT_RECEIVED("billing.payment_received"),
    PAYMENT_FAILED("billing.payment_failed"),
    PAYMENT_REFUNDED("billing.payment_refunded"),
    PAYMENT_CANCELLED("billing.payment_cancelled"),
    TRIAL_STARTED("billing.trial_started"),
    TRIAL_ENDING("billing.trial_ending"),
    CREDIT_NOTE_ISSUED("billing.credit_note_issued"),
    AUTOPAY_ON("billing.autopay_on"),
    AUTOPAY_ENDED("billing.autopay_ended"),
    AUTOPAY_FAILED("billing.autopay_failed"),
    AUTOPAY_OVER_LIMIT("billing.autopay_over_limit");

    private final String key;

    BillingEvent(String key) {
        this.key = key;
    }

    @Override
    public String key() {
        return key;
    }
}
