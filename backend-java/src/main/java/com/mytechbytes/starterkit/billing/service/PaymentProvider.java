package com.mytechbytes.starterkit.billing.service;

import com.mytechbytes.starterkit.billing.entity.Payment;

/**
 * A way money moves. Each way is one strategy; payments recorded by hand are {@link CashProvider}'s. A provider says
 * what became of the money; the books are kept by {@link PaymentService}.
 */
public interface PaymentProvider {

    /** What is to be taken or given back. */
    record Charge(String invoiceNumber, long amountMinor, String currency, String reference, boolean awaited) {
    }

    /** The standing the record starts in, and the provider's reference when it has one. */
    record Outcome(String status, String reference) {
    }

    /** The name kept with each record. */
    String name();

    Outcome take(Charge charge);

    Outcome giveBack(Charge charge, Payment original);
}
