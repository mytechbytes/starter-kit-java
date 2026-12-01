package com.mytechbytes.starterkit.billing.service;

import com.mytechbytes.starterkit.notifications.dto.Reason;
import com.mytechbytes.starterkit.billing.dto.BillingEvent;
import java.util.LinkedHashMap;

import com.mytechbytes.starterkit.billing.entity.Invoice;
import com.mytechbytes.starterkit.billing.entity.Payment;
import com.mytechbytes.starterkit.billing.repository.PaymentRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** How money that has moved is entered on an invoice, whether it was recorded by hand or came online. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class Ledger {

    private final PaymentRepository payments;
    private final BillingRecords records;

    Ledger(PaymentRepository payments, BillingRecords records) {
        this.payments = payments;
        this.records = records;
    }

    void receive(BillingTeam team, Invoice invoice, long amount) {
        invoice.move(invoice.paidMinor() + amount, invoice.refundedMinor());
        tell(team, BillingEvent.PAYMENT_RECEIVED, invoice, amount, "Outstanding", Money.format(
                Math.max(invoice.totalMinor() - invoice.paidMinor() - invoice.creditedMinor(), 0),
                invoice.currency()));
    }

    /** A refund of a payment has gone: the payment is refunded once all of it has. */
    void givenBack(BillingTeam team, Invoice invoice, Payment payment, Payment refund) {
        if (payments.given(payment.id()) == payment.amountMinor()) {
            payment.stand(Payment.REFUNDED);
        }
        invoice.move(invoice.paidMinor(), invoice.refundedMinor() + refund.amountMinor());
        records.record("billing.payment_refunded", "payment", refund.id(), invoice.teamId(), "invoice",
                invoice.number(), "refunds", payment.id().toString(), "amountMinor", refund.amountMinor(), "currency",
                refund.currency());
        tell(team, BillingEvent.PAYMENT_REFUNDED, invoice, refund.amountMinor());
    }

    /** Tells the team about money on an invoice. {@code more} are further names and values in turn. */
    void tell(BillingTeam team, Reason event, Invoice invoice, long amount, String... more) {
        var data = new LinkedHashMap<String, String>();
        data.put("Number", invoice.number());
        data.put("Amount", Money.format(amount, invoice.currency()));
        for (var i = 0; i < more.length; i += 2) {
            data.put(more[i], more[i + 1]);
        }
        records.tell(team, event, BillingRecords.invoicePath(invoice.teamId(), invoice.id()), data);
    }
}
