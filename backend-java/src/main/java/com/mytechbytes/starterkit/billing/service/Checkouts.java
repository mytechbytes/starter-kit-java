package com.mytechbytes.starterkit.billing.service;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.UUID;

import com.mytechbytes.starterkit.billing.entity.Checkout;
import com.mytechbytes.starterkit.billing.entity.Invoice;
import com.mytechbytes.starterkit.billing.entity.Payment;
import com.mytechbytes.starterkit.billing.repository.CheckoutRepository;
import com.mytechbytes.starterkit.billing.repository.PaymentRepository;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.billing.gateway.PaymentGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What every kind of online attempt shares: changing one with its invoice held, taking in money the provider says it
 * has, and asking for money back. No call to the provider is made inside a change; whatever is cut off between a call
 * and writing its answer is taken up again by the worker, and money is entered once however often it is reported.
 */
@Component
class Checkouts {

    private static final Logger LOG = LoggerFactory.getLogger(Checkouts.class);
    /** How soon what failed is tried again. */
    static final Duration SOON = Duration.ofMinutes(2);

    interface Work {
        void on(BillingTeam team, Invoice invoice, Checkout checkout);
    }

    private final CheckoutRepository checkouts;
    private final PaymentRepository payments;
    private final InvoiceHolds holds;
    private final Ledger ledger;
    private final BillingRecords records;
    private final TransactionTemplate transaction;
    private final Clock clock;

    Checkouts(CheckoutRepository checkouts, PaymentRepository payments, InvoiceHolds holds, Ledger ledger,
            BillingRecords records, TransactionTemplate transaction, Clock clock) {
        this.checkouts = checkouts;
        this.payments = payments;
        this.holds = holds;
        this.ledger = ledger;
        this.records = records;
        this.transaction = transaction;
        this.clock = clock;
    }

    Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    Checkout find(UUID id) {
        return checkouts.findById(id).orElseThrow(ApiException::notFound);
    }

    /** Changes one, in a change of its own, and hands it back as it then is. */
    Checkout change(UUID id, Work work) {
        return transaction.execute(status -> {
            var held = holds.hold(checkouts.invoiceOf(id).orElseThrow(ApiException::notFound));
            var checkout = checkouts.locked(id).orElseThrow(ApiException::notFound);
            work.on(held.team(), held.invoice(), checkout);
            return checkout;
        });
    }

    /** One name for one payment of one provider, so that it is entered once. */
    static UUID moneyKey(String provider, String id) {
        return UUID.nameUUIDFromBytes((provider + ":" + id).getBytes(StandardCharsets.UTF_8));
    }

    /** Money the provider has: entered on the invoice, or set aside to be given back where it does not fit. */
    void take(UUID id, PaymentGateway.Money money) {
        change(id, (team, invoice, checkout) -> {
            var before = checkouts.findByProviderAndProviderPaymentId(checkout.provider(), money.id());
            if (before.isPresent()) {
                if (before.get().id().equals(checkout.id())) {
                    checkout.wantCancelled(false);
                }
                return;
            }
            var now = now();
            if (checkout.providerPaymentId() != null) {
                var other = checkout.secondPayment(Ids.next(), now);
                other.received(money.id(), money.amountMinor(), money.currency(), now);
                other.note("this page was paid twice");
                setAside(invoice, checkouts.saveAndFlush(other));
                return;
            }
            checkout.received(money.id(), money.amountMinor(), money.currency(), now);
            checkout.wantCancelled(false);
            checkout.checked(now);
            var misfit = Invoice.CANCELLED.equals(invoice.status()) ? "the invoice was cancelled"
                    : !money.currency().equals(invoice.currency()) ? "it is in another currency than the invoice"
                    : money.amountMinor() > invoice.outstanding() ? "less than this was owed on the invoice" : "";
            checkout.note(misfit);
            if (!misfit.isEmpty()) {
                checkout.stand(Checkout.UNAPPLIED);
                setAside(invoice, checkout);
                return;
            }
            var payment = payments.saveAndFlush(new Payment(Ids.next(), new Payment.Facts(invoice.id(),
                    invoice.teamId(), Payment.PAYMENT, null, checkout.provider(), Payment.PAID, money.amountMinor(),
                    invoice.currency(), money.id(), LocalDate.ofInstant(now, ZoneOffset.UTC), "",
                    moneyKey(checkout.provider(), money.id())), null, now));
            checkout.paidBy(payment.id());
            records.record("billing.payment_received", "payment", payment.id(), invoice.teamId(), "invoice",
                    invoice.number(), "amountMinor", money.amountMinor(), "currency", money.currency(), "online",
                    true);
            ledger.receive(team, invoice, money.amountMinor());
        });
    }

    private void setAside(Invoice invoice, Checkout checkout) {
        records.record("billing.payment_unapplied", "checkout", checkout.id(), invoice.teamId(), "invoice",
                invoice.number(), "amountMinor", checkout.receivedMinor(), "currency", checkout.receivedCurrency(),
                "why", checkout.note());
    }

    /** The refund of a payment under our reference: the one already asked for, or one asked for now. */
    PaymentGateway.Refund refundOf(PaymentGateway gateway, String paymentId, long amount, UUID reference) {
        for (var refund : gateway.refunds(paymentId)) {
            if (refund.reference().equals(reference.toString())) {
                return refund;
            }
        }
        try {
            return gateway.refund(paymentId, amount, reference.toString());
        } catch (PaymentGateway.Rejected e) {
            // Asked twice at once: what was made is found the next time.
            if (e.getMessage().toLowerCase(Locale.ROOT).contains("duplicate")) {
                throw e;
            }
            LOG.warn("the payment provider refused a refund: {}", e.getMessage());
            return new PaymentGateway.Refund("", paymentId, reference.toString(), amount, "",
                    PaymentGateway.RefundStatus.FAILED);
        }
    }
}
