package com.mytechbytes.starterkit.billing.service;

import com.mytechbytes.starterkit.common.text.Sentence;
import com.mytechbytes.starterkit.billing.dto.BillingEvent;
import com.mytechbytes.starterkit.billing.dto.BillingMessage;
import com.mytechbytes.starterkit.billing.gateway.OnlineAccounts;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.billing.dto.BillingInputs;
import com.mytechbytes.starterkit.billing.entity.Invoice;
import com.mytechbytes.starterkit.billing.entity.Payment;
import com.mytechbytes.starterkit.billing.repository.PaymentRepository;
import com.mytechbytes.starterkit.common.access.Permissions;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.common.id.Rows;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.common.text.Text;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Recording money, settling what was awaited, correcting records and giving money back. Each change holds the team and
 * the invoice, so that the sums it checks cannot move under it. A request carries a key of its own: sent again, it
 * answers with the record it made, and records nothing twice.
 */
@Service
@Transactional
public class PaymentService {

    private static final String CREATE = "platform:billing.payment.create";
    private static final String UPDATE = "platform:billing.payment.update";

    private final PaymentRepository payments;
    private final InvoiceHolds holds;
    private final Ledger ledger;
    private final OnlineAccounts accounts;
    private final List<PaymentProvider> providers;
    private final BillingRecords records;
    private final Permissions permissions;
    private final Clock clock;

    PaymentService(PaymentRepository payments, InvoiceHolds holds, Ledger ledger, OnlineAccounts accounts,
            List<PaymentProvider> providers, BillingRecords records, Permissions permissions, Clock clock) {
        this.payments = payments;
        this.holds = holds;
        this.ledger = ledger;
        this.accounts = accounts;
        this.providers = providers;
        this.records = records;
        this.permissions = permissions;
        this.clock = clock;
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private PaymentProvider provider(String name) {
        return providers.stream().filter(p -> p.name().equals(name)).findFirst()
                .orElseThrow(() -> Checks.conflict(BillingMessage.PROVIDER_NOT_SET_UP));
    }

    /** What a request to record or return money says, tidied. */
    private record Said(long amountMinor, LocalDate paidOn, UUID key, String reference, String notes) {
    }

    private Said check(long amount, String paid, UUID key, String reference, String notes) {
        var paidOn = Checks.day("paidOn", paid);
        if (paidOn == null) {
            throw Checks.field("paidOn", BillingMessage.ENTER_THE_DATE);
        }
        var problems = new LinkedHashMap<String, Text>();
        if (amount <= 0 || amount > Money.MOST) {
            problems.put("amountMinor", Text.of(BillingMessage.AMOUNT_ABOVE_ZERO));
        }
        if (paidOn.isAfter(today().plusDays(1)) || paidOn.isBefore(today().minusYears(5))) {
            problems.put("paidOn", Text.of(BillingMessage.DAY_PASSED));
        }
        var ref = Checks.trimmed(reference);
        if (Checks.longerThan(ref, 100)) {
            problems.put("reference", BillingSettings.atMost(100));
        }
        var written = Checks.trimmed(notes);
        if (Checks.longerThan(written, 1000)) {
            problems.put("notes", BillingSettings.atMost(1000));
        }
        if (key == null || key.getMostSignificantBits() == 0 && key.getLeastSignificantBits() == 0) {
            problems.put("idempotencyKey", Text.of(BillingMessage.NEW_KEY_EACH));
        }
        if (!problems.isEmpty()) {
            throw ApiException.invalidInputs(problems);
        }
        return new Said(amount, paidOn, key, ref, written);
    }

    /** The record this request made before, if it did. A key used for something else is refused. */
    private Optional<Payment> repeated(UUID key, UUID invoiceId, String kind, long amount, UUID refunds) {
        var before = payments.findByIdempotencyKey(key);
        before.ifPresent(p -> {
            if (!p.invoiceId().equals(invoiceId) || !p.kind().equals(kind) || p.amountMinor() != amount
                    || refunds != null && !Objects.equals(p.refundsPaymentId(), refunds)) {
                throw Checks.conflict(BillingMessage.KEY_RECORDED_ELSE);
            }
        });
        return before;
    }

    private Payment insert(Payment.Facts facts, UUID by) {
        try {
            return payments.saveAndFlush(new Payment(Ids.next(), facts, by,
                    clock.instant().truncatedTo(ChronoUnit.MICROS)));
        } catch (DataIntegrityViolationException e) {
            // Sent twice at once for different invoices: the database lets one through.
            if (Rows.brokenRule(e).filter("payments_idempotency_key"::equals).isPresent()) {
                throw Checks.conflict(BillingMessage.KEY_RECORDED_ELSE);
            }
            throw e;
        }
    }

    private static ApiException tooMuch(Sentence message, long left, String currency) {
        return ApiException.field("amountMinor", message, Map.of("currency", Money.format(left, currency)));
    }

    public UUID record(UUID by, UUID invoiceId, BillingInputs.Payment in) {
        permissions.require(by, CREATE);
        if (!Payment.PAID.equals(in.status()) && !Payment.PENDING.equals(in.status())) {
            throw Checks.field("status", BillingMessage.RECEIVED_OR_AWAITED);
        }
        var said = check(in.amountMinor(), in.paidOn(), in.idempotencyKey(), in.reference(), in.notes());
        var held = holds.hold(invoiceId);
        var invoice = held.invoice();
        var before = repeated(said.key(), invoiceId, Payment.PAYMENT, said.amountMinor(), null);
        if (before.isPresent()) {
            return before.get().id();
        }
        if (invoice.outstanding() == 0) {
            throw Checks.conflict(BillingMessage.NOTHING_OWED);
        }
        if (!invoice.currency().equals(in.currency())) {
            var text = Text.of(BillingMessage.INVOICE_CURRENCY, Map.of("currency", invoice.currency()));
            throw ApiException.invalidInputs(Map.of("currency", text));
        }
        var awaited = payments.awaited(invoiceId);
        var left = invoice.outstanding() - awaited;
        if (said.amountMinor() > left) {
            throw tooMuch(awaited > 0 ? BillingMessage.LEFT_TO_PAY_AWAITED : BillingMessage.LEFT_TO_PAY, left, invoice.currency());
        }
        var provider = provider(CashProvider.NAME);
        var outcome = provider.take(new PaymentProvider.Charge(invoice.number(), said.amountMinor(),
                invoice.currency(), said.reference(), Payment.PENDING.equals(in.status())));
        var reference = outcome.reference().isEmpty() ? said.reference() : outcome.reference();
        var payment = insert(new Payment.Facts(invoiceId, invoice.teamId(), Payment.PAYMENT, null, provider.name(),
                outcome.status(), said.amountMinor(), invoice.currency(), reference, said.paidOn(), said.notes(),
                said.key()), by);
        records.record("billing.payment_recorded", "payment", payment.id(), invoice.teamId(), "invoice",
                invoice.number(), "amountMinor", said.amountMinor(), "currency", invoice.currency(), "status",
                outcome.status());
        if (Payment.PAID.equals(outcome.status())) {
            ledger.receive(held.team(), invoice, said.amountMinor());
        }
        return payment.id();
    }

    private record HeldPayment(BillingTeam team, Invoice invoice, Payment payment) {
    }

    private HeldPayment hold(UUID paymentId) {
        var invoiceId = payments.invoiceOf(paymentId).orElseThrow(ApiException::notFound);
        var held = holds.hold(invoiceId);
        // Read once the invoice is held, so that its standing is the latest.
        var payment = payments.findById(paymentId).orElseThrow(ApiException::notFound);
        return new HeldPayment(held.team(), held.invoice(), payment);
    }

    /** What became of money that was awaited. */
    public void settle(UUID by, UUID paymentId, boolean received) {
        permissions.require(by, UPDATE);
        var held = hold(paymentId);
        var payment = held.payment();
        var invoice = held.invoice();
        if (!CashProvider.NAME.equals(payment.provider())) {
            throw Checks.conflict(BillingMessage.PROVIDER_DECIDES);
        }
        if (!Payment.PAYMENT.equals(payment.kind()) || !Payment.PENDING.equals(payment.status())) {
            throw Checks.conflict(BillingMessage.NOT_AWAITED);
        }
        if (received && payment.amountMinor() > invoice.outstanding()) {
            throw Checks.conflict(BillingMessage.OWED_LESS_NOW);
        }
        payment.stand(received ? Payment.PAID : Payment.FAILED);
        records.record(received ? "billing.payment_received" : "billing.payment_failed", "payment", paymentId,
                invoice.teamId(), "invoice", invoice.number(), "amountMinor", payment.amountMinor(), "currency",
                payment.currency());
        if (received) {
            ledger.receive(held.team(), invoice, payment.amountMinor());
        } else {
            ledger.tell(held.team(), BillingEvent.PAYMENT_FAILED, invoice, payment.amountMinor());
        }
    }

    /** Withdraws a record made by mistake. It stays, marked as no longer counted. */
    public void cancel(UUID by, UUID paymentId, String why) {
        permissions.require(by, UPDATE);
        var reason = Checks.trimmed(why);
        if (reason.isEmpty() || Checks.longerThan(reason, 300)) {
            throw Checks.field("reason", Message.SAY_WHY);
        }
        var held = hold(paymentId);
        var payment = held.payment();
        var invoice = held.invoice();
        if (Payment.CANCELLED.equals(payment.status()) || Payment.FAILED.equals(payment.status())) {
            throw Checks.conflict(BillingMessage.NOT_COUNTED);
        }
        if (!CashProvider.NAME.equals(payment.provider())) {
            throw Checks.conflict(BillingMessage.ONLINE_RECORD_STAYS);
        }
        if (Invoice.CANCELLED.equals(invoice.status())) {
            throw Checks.conflict(BillingMessage.CANCELLED_CLOSED);
        }
        var counted = !Payment.PENDING.equals(payment.status());
        var paid = invoice.paidMinor();
        var refunded = invoice.refundedMinor();
        if (Payment.PAYMENT.equals(payment.kind())) {
            if (payments.hasRefunds(paymentId)) {
                throw Checks.conflict(BillingMessage.REFUNDS_FIRST);
            }
            if (counted) {
                paid -= payment.amountMinor();
                if (paid < refunded + invoice.convertedMinor() + payments.returning(invoice.id())) {
                    throw Checks.conflict(BillingMessage.CREDIT_RECORD_STAYS);
                }
            }
        } else {
            refunded -= payment.amountMinor();
        }
        payment.cancel(reason);
        if (Payment.REFUND.equals(payment.kind())) {
            payments.findById(payment.refundsPaymentId()).orElseThrow().stand(Payment.PAID);
        }
        if (counted) {
            invoice.move(paid, refunded);
        }
        records.record("billing.payment_cancelled", "payment", paymentId, invoice.teamId(), "invoice",
                invoice.number(), "kind", payment.kind(), "amountMinor", payment.amountMinor(), "reason", reason);
        ledger.tell(held.team(), BillingEvent.PAYMENT_CANCELLED, invoice, payment.amountMinor());
    }

    /** Gives back money from a payment, and no more than is left of it. */
    public UUID refund(UUID by, UUID paymentId, BillingInputs.Refund in) {
        permissions.require(by, UPDATE);
        var said = check(in.amountMinor(), in.paidOn(), in.idempotencyKey(), in.reference(), in.notes());
        var held = hold(paymentId);
        var payment = held.payment();
        var invoice = held.invoice();
        var before = repeated(said.key(), invoice.id(), Payment.REFUND, said.amountMinor(), paymentId);
        if (before.isPresent()) {
            return before.get().id();
        }
        if (!Payment.PAYMENT.equals(payment.kind()) || !Payment.PAID.equals(payment.status())) {
            throw Checks.conflict(BillingMessage.REFUND_RECEIVED_ONLY);
        }
        var left = payment.amountMinor() - payments.reserved(paymentId);
        var ofInvoice = invoice.paidMinor() - invoice.refundedMinor() - invoice.convertedMinor()
                - payments.returning(invoice.id());
        if (said.amountMinor() > left) {
            throw tooMuch(BillingMessage.REFUND_LEFT, left, payment.currency());
        }
        if (said.amountMinor() > ofInvoice) {
            throw ApiException.field("amountMinor", BillingMessage.REFUND_BECAME_CREDIT,
                    Map.of("x", Money.format(Math.max(ofInvoice, 0), payment.currency())));
        }
        // Money taken online goes back through the provider, which says when it has.
        if (accounts.gateway().filter(g -> g.name().equals(payment.provider())).isPresent()) {
            var asked = insert(new Payment.Facts(invoice.id(), invoice.teamId(), Payment.REFUND, paymentId,
                    payment.provider(), Payment.PENDING, said.amountMinor(), payment.currency(), said.reference(),
                    today(), said.notes(), said.key()), by);
            asked.askAgain(clock.instant().plus(Checkouts.SOON), "");
            records.record("billing.refund_requested", "payment", asked.id(), invoice.teamId(), "invoice",
                    invoice.number(), "refunds", paymentId.toString(), "amountMinor", said.amountMinor(), "currency",
                    payment.currency());
            return asked.id();
        }
        var provider = provider(payment.provider());
        var outcome = provider.giveBack(new PaymentProvider.Charge(invoice.number(), said.amountMinor(),
                payment.currency(), said.reference(), false), payment);
        if (!Payment.PAID.equals(outcome.status())) {
            throw new IllegalStateException("the payment provider did not return the money at once");
        }
        var reference = outcome.reference().isEmpty() ? said.reference() : outcome.reference();
        var refund = insert(new Payment.Facts(invoice.id(), invoice.teamId(), Payment.REFUND, paymentId,
                payment.provider(), Payment.PAID, said.amountMinor(), payment.currency(), reference, said.paidOn(),
                said.notes(), said.key()), by);
        if (said.amountMinor() == left) {
            payment.stand(Payment.REFUNDED);
        }
        invoice.move(invoice.paidMinor(), invoice.refundedMinor() + said.amountMinor());
        records.record("billing.payment_refunded", "payment", refund.id(), invoice.teamId(), "invoice",
                invoice.number(), "refunds", paymentId.toString(), "amountMinor", said.amountMinor(), "currency",
                payment.currency());
        ledger.tell(held.team(), BillingEvent.PAYMENT_REFUNDED, invoice, said.amountMinor());
        return refund.id();
    }
}
