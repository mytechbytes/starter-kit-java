package com.mytechbytes.starterkit.billing.service;

import com.mytechbytes.starterkit.billing.entity.Payment;
import org.springframework.stereotype.Component;

/** Money handed over outside the application, and recorded by whoever received it. */
@Component
class CashProvider implements PaymentProvider {

    static final String NAME = "cash";

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Outcome take(Charge charge) {
        return new Outcome(charge.awaited() ? Payment.PENDING : Payment.PAID, "");
    }

    @Override
    public Outcome giveBack(Charge charge, Payment original) {
        return new Outcome(Payment.PAID, "");
    }
}
