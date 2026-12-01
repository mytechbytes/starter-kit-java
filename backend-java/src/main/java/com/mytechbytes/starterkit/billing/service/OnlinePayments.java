package com.mytechbytes.starterkit.billing.service;

import com.mytechbytes.starterkit.billing.dto.BillingMessage;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

import com.mytechbytes.starterkit.billing.dto.BillingViews;
import com.mytechbytes.starterkit.billing.entity.Checkout;
import com.mytechbytes.starterkit.billing.entity.Payment;
import com.mytechbytes.starterkit.billing.repository.CheckoutRepository;
import com.mytechbytes.starterkit.billing.repository.PaymentMethodRepository;
import com.mytechbytes.starterkit.billing.repository.PaymentRepository;
import com.mytechbytes.starterkit.common.access.Permissions;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.config.Settings;
import com.mytechbytes.starterkit.billing.gateway.OnlineAccounts;
import com.mytechbytes.starterkit.billing.gateway.PaymentGateway;
import com.mytechbytes.starterkit.users.service.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Paying online: the payer's page, the provider's news, money given back, and what time brings to each. */
@Service
public class OnlinePayments {

    private static final Logger LOG = LoggerFactory.getLogger(OnlinePayments.class);

    /** How long a payment page is good for, and how much of that must be left for it to be used again. */
    private static final Duration LIFE = Duration.ofHours(24);
    private static final Duration REUSE_MARGIN = Duration.ofHours(1);
    private static final Duration CREATING_LIMIT = Duration.ofMinutes(2);
    private static final Duration FIRST_CHECK = Duration.ofMinutes(10);
    private static final Duration LATER_CHECK = Duration.ofMinutes(30);
    private static final Duration CHECK_PAUSE = Duration.ofSeconds(3);
    private static final int BATCH = 50;

    private final Checkouts attempts;
    private final Autopay autopay;
    private final CheckoutRepository checkouts;
    private final PaymentRepository payments;
    private final PaymentMethodRepository methods;
    private final InvoiceHolds holds;
    private final Ledger ledger;
    private final BillingRecords records;
    private final OnlineAccounts accounts;
    private final UserService users;
    private final Permissions permissions;
    private final TransactionTemplate transaction;
    private final String origin;

    OnlinePayments(Checkouts attempts, Autopay autopay, CheckoutRepository checkouts, PaymentRepository payments,
            PaymentMethodRepository methods, InvoiceHolds holds, Ledger ledger, BillingRecords records,
            OnlineAccounts accounts, UserService users, Permissions permissions, TransactionTemplate transaction,
            Settings settings) {
        this.attempts = attempts;
        this.autopay = autopay;
        this.checkouts = checkouts;
        this.payments = payments;
        this.methods = methods;
        this.holds = holds;
        this.ledger = ledger;
        this.records = records;
        this.accounts = accounts;
        this.users = users;
        this.permissions = permissions;
        this.transaction = transaction;
        this.origin = settings.appOrigin();
    }

    /** What is set up, and the address the provider is to be given for its news; empty where nothing is. */
    public BillingViews.Online setUp() {
        return accounts.gateway()
                .map(g -> new BillingViews.Online(g.name(), origin + "/api/v1/billing/" + g.name() + "/callback"))
                .orElseGet(() -> new BillingViews.Online("", ""));
    }

    /** Whether {@code due} of a currency can be paid online. */
    public boolean payable(long due, String currency) {
        return due > 0 && accounts.gateway().filter(g -> g.payable(due, currency)).isPresent();
    }

    private PaymentGateway gateway() {
        return accounts.gateway().orElseThrow(() -> Checks.conflict(BillingMessage.ONLINE_NOT_SET_UP));
    }

    private record Started(Checkout checkout, boolean reused, String number, String teamName) {
    }

    /** A page to pay what is owed on an invoice. One still good for the same amount is used again. */
    public BillingViews.Started pay(UUID by, UUID teamId, UUID invoiceId) {
        permissions.requireInTeam(by, teamId, "team:billing.payment.create");
        var gateway = gateway();
        var started = transaction.execute(status -> start(gateway, by, teamId, invoiceId));
        if (started.reused()) {
            return new BillingViews.Started(started.checkout().id(), started.checkout().url());
        }
        var payer = users.find(by).orElseThrow(ApiException::unauthorized);
        var checkout = started.checkout();
        PaymentGateway.Link link = null;
        RuntimeException failed = null;
        try {
            link = gateway.createLink(new PaymentGateway.LinkRequest(checkout.id().toString(), checkout.amountMinor(),
                    checkout.currency(), "Invoice " + started.number() + " — " + started.teamName(),
                    payer.displayName(), payer.email() == null ? "" : payer.email(),
                    origin + BillingRecords.invoicePath(teamId, invoiceId) + "?checkout=" + checkout.id(),
                    checkout.expiresAt()));
        } catch (PaymentGateway.Rejected | PaymentGateway.Unreachable e) {
            failed = e;
        }
        var made = link;
        var written = attempts.change(checkout.id(), (team, invoice, c) -> {
            var now = attempts.now();
            if (made == null) {
                if (Checkout.CREATING.equals(c.status())) {
                    c.stand(Checkout.FAILED, "the provider did not make a page");
                }
                return;
            }
            c.page(made.id(), made.url());
            if (Checkout.CREATING.equals(c.status())) {
                c.stand(Checkout.OPEN);
                c.askAgainAt(now.plus(FIRST_CHECK));
            } else if (Checkout.CANCELLED.equals(c.status())) {
                c.wantCancelled(true);
                c.askAgainAt(now);
            }
        });
        if (failed != null) {
            LOG.error("could not make a payment page: {}", failed.getMessage());
            throw ApiException.providerAway(BillingMessage.PROVIDER_AWAY);
        }
        return new BillingViews.Started(written.id(), written.url());
    }

    private Started start(PaymentGateway gateway, UUID by, UUID teamId, UUID invoiceId) {
        var held = holds.hold(invoiceId);
        var invoice = held.invoice();
        if (!invoice.teamId().equals(teamId) || invoice.number() == null) {
            throw ApiException.notFound();
        }
        if (invoice.outstanding() == 0) {
            throw Checks.conflict(BillingMessage.NOTHING_OWED);
        }
        var due = invoice.outstanding() - payments.awaited(invoiceId);
        if (due <= 0) {
            throw Checks.conflict(BillingMessage.AWAITED_COVER);
        }
        if (!gateway.payable(due, invoice.currency())) {
            throw Checks.conflict(BillingMessage.CANNOT_PAY_ONLINE);
        }
        var now = attempts.now();
        var open = checkouts.open(invoiceId).orElse(null);
        if (open != null) {
            if (Checkout.CHARGE.equals(open.kind())) {
                if (open.attempt() == 1 || open.linkId() != null) {
                    throw Checks.conflict(BillingMessage.BEING_CHARGED);
                }
                // A later try that has not begun gives way to the payer.
                open.stand(Checkout.CANCELLED, "paid another way");
            } else if (Checkout.CREATING.equals(open.status())
                    && open.createdAt().plus(CREATING_LIMIT).isAfter(now)) {
                throw Checks.conflict(BillingMessage.PAYMENT_STARTING);
            } else if (Checkout.OPEN.equals(open.status()) && open.amountMinor() == due
                    && open.provider().equals(gateway.name()) && open.expiresAt().isAfter(now.plus(REUSE_MARGIN))) {
                return new Started(open, true, invoice.number(), held.team().name());
            } else {
                open.retire(now);
            }
            // The old one first: an invoice waits for one at most.
            checkouts.flush();
        }
        var checkout = checkouts.saveAndFlush(Checkout.page(Ids.next(),
                new Checkout.Of(invoiceId, teamId, gateway.name(), due, invoice.currency()), by, now.plus(LIFE),
                now.plus(CREATING_LIMIT), now));
        records.record("billing.checkout_started", "checkout", checkout.id(), teamId, "invoice", invoice.number(),
                "amountMinor", due, "currency", invoice.currency());
        return new Started(checkout, false, invoice.number(), held.team().name());
    }

    private static BillingViews.Checkout view(Checkout c) {
        return new BillingViews.Checkout(c.id(), c.invoiceId(), c.status(), c.amountMinor(), c.currency());
    }

    /** How a team's attempt stands, asking the provider first if it may know more. */
    public BillingViews.Checkout check(UUID teamId, UUID id) {
        var checkout = attempts.find(id);
        if (!checkout.teamId().equals(teamId)) {
            throw ApiException.notFound();
        }
        if (mayAsk(checkout) && (checkout.checkedAt() == null
                || !checkout.checkedAt().plus(CHECK_PAUSE).isAfter(attempts.now()))) {
            try {
                ask(checkout);
            } catch (RuntimeException e) {
                LOG.warn("could not ask about a payment {}: {}", id, e.getMessage());
            }
            checkout = attempts.find(id);
        }
        return view(checkout);
    }

    private boolean mayAsk(Checkout c) {
        return accounts.gateway().filter(g -> g.name().equals(c.provider())).isPresent() && c.linkId() != null
                && c.providerPaymentId() == null;
    }

    private void ask(Checkout checkout) {
        if (Checkout.CHARGE.equals(checkout.kind())) {
            autopay.pursue(checkout.id());
            return;
        }
        PaymentGateway.LinkState state;
        try {
            state = gateway().link(checkout.linkId());
        } catch (PaymentGateway.Rejected | PaymentGateway.Unreachable e) {
            attempts.change(checkout.id(), (team, invoice, c) -> {
                c.checked(attempts.now());
                c.askAgainAt(attempts.now().plus(Checkouts.SOON));
            });
            throw e;
        }
        if (!state.payments().isEmpty()) {
            state.payments().forEach(money -> attempts.take(checkout.id(), money));
        } else if (state.status() == PaymentGateway.LinkStatus.EXPIRED) {
            close(checkout.id(), Checkout.EXPIRED);
        } else if (state.status() == PaymentGateway.LinkStatus.CANCELLED) {
            close(checkout.id(), Checkout.CANCELLED);
        } else {
            attempts.change(checkout.id(), (team, invoice, c) -> {
                c.checked(attempts.now());
                c.askAgainAt(attempts.now().plus(LATER_CHECK));
            });
        }
    }

    private void close(UUID id, String status) {
        attempts.change(id, (team, invoice, c) -> {
            if (c.waiting()) {
                c.stand(status);
            }
            c.wantCancelled(false);
            c.checked(attempts.now());
        });
    }

    // --- The provider's news.

    /** News posted by the provider. It needs no sign-in: it is signed, and read only if the signature holds. */
    public void news(String provider, UnaryOperator<String> header, byte[] body) {
        var gateway = accounts.gateway().filter(g -> g.name().equals(provider)).orElseThrow(ApiException::notFound);
        PaymentGateway.Event event;
        try {
            event = gateway.callback(header, body);
        } catch (PaymentGateway.BadSignature e) {
            throw ApiException.badRequest(BillingMessage.CALLBACK_SIGNATURE);
        } catch (RuntimeException e) {
            throw ApiException.badRequest(Message.UNREADABLE);
        }
        switch (event.kind()) {
            case LINK_PAID, LINK_EXPIRED, LINK_CANCELLED -> {
                var checkout = about(gateway, event);
                if (checkout.isEmpty()) {
                    LOG.warn("news of a payment page this installation does not know: {}", event.kind());
                } else if (event.kind() == PaymentGateway.EventKind.LINK_PAID) {
                    attempts.take(checkout.get().id(), event.payment());
                } else {
                    close(checkout.get().id(), event.kind() == PaymentGateway.EventKind.LINK_EXPIRED
                            ? Checkout.EXPIRED : Checkout.CANCELLED);
                }
            }
            case REFUND_CHANGED -> refundNews(gateway, event.refund());
            case MANDATE_CHANGED -> autopay.cardNews(gateway.name(), event.mandateId(), event.cardId());
            case CHARGE_CHANGED -> autopay.chargeNews(gateway.name(), event.orderId());
            default -> { }
        }
    }

    private static Optional<UUID> id(String reference) {
        try {
            return reference.length() == 36 ? Optional.of(UUID.fromString(reference)) : Optional.empty();
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    // By the page's name, or by our reference for a page whose answer never reached us.
    private Optional<Checkout> about(PaymentGateway gateway, PaymentGateway.Event event) {
        return checkouts.findByProviderAndLinkId(gateway.name(), event.linkId())
                .or(() -> id(event.reference()).flatMap(checkouts::findById)
                        .filter(c -> c.provider().equals(gateway.name()) && c.linkId() == null));
    }

    private void refundNews(PaymentGateway gateway, PaymentGateway.Refund news) {
        var provider = gateway.name();
        var ours = id(news.reference());
        if (ours.isPresent()) {
            var payment = payments.findById(ours.get())
                    .filter(p -> p.provider().equals(provider) && Payment.REFUND.equals(p.kind()));
            if (payment.isPresent()) {
                settleRefund(ours.get(), news);
                return;
            }
            var checkout = checkouts.findById(ours.get()).filter(c -> c.provider().equals(provider)
                    && news.paymentId().equals(c.providerPaymentId()));
            if (checkout.isPresent()) {
                settleReturn(ours.get(), news);
                return;
            }
        }
        // Made at the provider by hand.
        if (news.status() != PaymentGateway.RefundStatus.PROCESSED) {
            return;
        }
        var aside = checkouts.findByProviderAndProviderPaymentId(provider, news.paymentId())
                .filter(c -> Checkout.UNAPPLIED.equals(c.status()) || Checkout.RETURNING.equals(c.status()));
        if (aside.isPresent()) {
            if (news.amountMinor() < aside.get().receivedMinor()) {
                LOG.warn("part of unapplied money was given back at the provider: checkout {}", aside.get().id());
            } else {
                settleReturn(aside.get().id(), news);
            }
            return;
        }
        var known = payments.fromProvider(provider, news.id(), Payment.REFUND).stream().findFirst();
        if (known.isPresent()) {
            settleRefund(known.get().id(), news);
            return;
        }
        payments.fromProvider(provider, news.paymentId(), Payment.PAYMENT).stream().findFirst()
                .ifPresent(payment -> recordOutsideRefund(payment.id(), news));
    }

    // Changes a payment record with its invoice held.
    private void onPayment(UUID paymentId, java.util.function.BiConsumer<InvoiceHolds.Held, Payment> work) {
        transaction.executeWithoutResult(status -> {
            var held = holds.hold(payments.invoiceOf(paymentId).orElseThrow(ApiException::notFound));
            work.accept(held, payments.findById(paymentId).orElseThrow());
        });
    }

    private void recordOutsideRefund(UUID paymentId, PaymentGateway.Refund news) {
        onPayment(paymentId, (held, payment) -> {
            var invoice = held.invoice();
            var key = Checkouts.moneyKey(payment.provider(), news.id());
            if (payments.findByIdempotencyKey(key).isPresent()
                    || !payments.fromProvider(payment.provider(), news.id(), Payment.REFUND).isEmpty()) {
                return;
            }
            var room = Math.min(payment.amountMinor() - payments.reserved(paymentId), invoice.paidMinor()
                    - invoice.refundedMinor() - invoice.convertedMinor() - payments.returning(invoice.id()));
            if (!Payment.PAID.equals(payment.status()) || !news.currency().equals(payment.currency())
                    || news.amountMinor() > room) {
                LOG.error("a refund made at the provider does not fit the books: payment {}, refund {}", paymentId,
                        news.id());
                return;
            }
            var now = attempts.now();
            var refund = payments.saveAndFlush(new Payment(Ids.next(), new Payment.Facts(invoice.id(),
                    invoice.teamId(), Payment.REFUND, paymentId, payment.provider(), Payment.PAID, news.amountMinor(),
                    payment.currency(), news.id(), LocalDate.ofInstant(now, ZoneOffset.UTC), "", key), null, now));
            ledger.givenBack(held.team(), invoice, payment, refund);
        });
    }

    private void settleRefund(UUID id, PaymentGateway.Refund news) {
        onPayment(id, (held, refund) -> {
            if (!Payment.PENDING.equals(refund.status()) || !Payment.REFUND.equals(refund.kind())) {
                return;
            }
            var invoice = held.invoice();
            var payment = payments.findById(refund.refundsPaymentId()).orElseThrow();
            if (!news.paymentId().equals(payment.reference())) {
                return;
            }
            if (news.status() == PaymentGateway.RefundStatus.PENDING) {
                refund.askAgain(attempts.now().plus(LATER_CHECK), news.id());
                return;
            }
            refund.askAgain(null, news.id());
            if (news.status() == PaymentGateway.RefundStatus.FAILED) {
                refund.failed(BillingMessage.PROVIDER_REFUND_FAILED.english());
                records.record("billing.refund_failed", "payment", id, invoice.teamId(), "invoice", invoice.number(),
                        "amountMinor", refund.amountMinor(), "currency", refund.currency());
                return;
            }
            refund.stand(Payment.PAID);
            ledger.givenBack(held.team(), invoice, payment, refund);
        });
    }

    /** Asks the provider for a refund recorded as awaited, if this is one. A failure is tried again by the worker. */
    public void sendRefund(UUID id) {
        try {
            askForRefund(id);
        } catch (RuntimeException e) {
            LOG.warn("could not ask for a refund yet: payment {}: {}", id, e.getMessage());
        }
    }

    private void askForRefund(UUID id) {
        var refund = payments.findById(id).orElseThrow();
        var gateway = accounts.gateway().filter(g -> g.name().equals(refund.provider())).orElse(null);
        if (gateway == null || !Payment.PENDING.equals(refund.status()) || refund.refundsPaymentId() == null) {
            return;
        }
        var payment = payments.findById(refund.refundsPaymentId()).orElseThrow();
        PaymentGateway.Refund news;
        try {
            news = attempts.refundOf(gateway, payment.reference(), refund.amountMinor(), id);
        } catch (PaymentGateway.Rejected | PaymentGateway.Unreachable e) {
            onPayment(id, (held, waiting) -> waiting.askAgain(attempts.now().plus(Checkouts.SOON), ""));
            throw e;
        }
        settleRefund(id, news);
    }

    // --- Money that fits no invoice.

    public List<BillingViews.Unapplied> unapplied() {
        return checkouts.unapplied().stream().map(row -> {
            var c = checkouts.findById((UUID) row[0]).orElseThrow();
            return new BillingViews.Unapplied(c.id(), c.invoiceId(), (String) row[1], c.teamId(), (String) row[2],
                    c.status(), c.receivedMinor(), c.receivedCurrency(), c.provider(), c.providerPaymentId(),
                    c.note(), c.receivedAt());
        }).toList();
    }

    /** Gives back money that fits no invoice. */
    public void giveBack(UUID by, UUID id) {
        permissions.require(by, "platform:billing.payment.update");
        var gateway = gateway();
        attempts.change(id, (team, invoice, c) -> {
            if (!Checkout.UNAPPLIED.equals(c.status()) || !c.provider().equals(gateway.name())) {
                throw Checks.conflict(BillingMessage.NOT_WAITING_BACK);
            }
            c.stand(Checkout.RETURNING, "");
            c.askAgainAt(attempts.now());
            records.record("billing.payment_return_requested", "checkout", id, c.teamId(), "invoice",
                    invoice.number(), "amountMinor", c.receivedMinor(), "currency", c.receivedCurrency());
        });
        try {
            sendReturn(id);
        } catch (RuntimeException e) {
            LOG.warn("could not give money back yet: checkout {}: {}", id, e.getMessage());
        }
    }

    private void sendReturn(UUID id) {
        var checkout = attempts.find(id);
        var gateway = accounts.gateway().filter(g -> g.name().equals(checkout.provider())).orElse(null);
        if (gateway == null || !Checkout.RETURNING.equals(checkout.status())) {
            return;
        }
        PaymentGateway.Refund news;
        try {
            news = attempts.refundOf(gateway, checkout.providerPaymentId(), checkout.receivedMinor(), id);
        } catch (PaymentGateway.Rejected | PaymentGateway.Unreachable e) {
            attempts.change(id, (team, invoice, c) -> c.askAgainAt(attempts.now().plus(Checkouts.SOON)));
            throw e;
        }
        settleReturn(id, news);
    }

    private void settleReturn(UUID id, PaymentGateway.Refund news) {
        attempts.change(id, (team, invoice, c) -> {
            if (!Checkout.RETURNING.equals(c.status()) && !Checkout.UNAPPLIED.equals(c.status())
                    || !news.paymentId().equals(c.providerPaymentId())) {
                return;
            }
            switch (news.status()) {
                case PENDING -> {
                    c.stand(Checkout.RETURNING);
                    c.askAgainAt(attempts.now().plus(LATER_CHECK));
                }
                case FAILED -> c.stand(Checkout.UNAPPLIED, "the provider could not give it back");
                default -> {
                    c.stand(Checkout.RETURNED, "");
                    records.record("billing.payment_returned", "checkout", id, c.teamId(), "invoice",
                            invoice.number(), "amountMinor", c.receivedMinor(), "currency", c.receivedCurrency());
                }
            }
        });
    }

    // --- What time brings.

    /**
     * Withdraws pages that should no longer be paid, asks about what has not been heard of, finishes refunds and looks
     * after saved cards. One that fails does not stop the rest; the first failure is thrown at the end.
     */
    public void reconcile() {
        if (accounts.gateway().isEmpty()) {
            return;
        }
        var failures = new ArrayList<RuntimeException>();
        each(checkouts.unpayable(BATCH), id -> attempts.change(id, (team, invoice, c) -> {
            if (Checkout.OPEN.equals(c.status())) {
                c.retire(attempts.now());
            }
        }), failures);
        each(checkouts.due(attempts.now(), BATCH), this::look, failures);
        each(payments.dueRefunds(attempts.now(), BATCH), this::askForRefund, failures);
        each(methods.due(attempts.now(), BATCH), autopay::look, failures);
        if (!failures.isEmpty()) {
            throw failures.getFirst();
        }
    }

    private static void each(List<UUID> due, Consumer<UUID> task, List<RuntimeException> failures) {
        for (var id : due) {
            try {
                task.accept(id);
            } catch (RuntimeException e) {
                LOG.warn("online payments: {} failed: {}", id, e.getMessage());
                failures.add(e);
            }
        }
    }

    private void look(UUID id) {
        var checkout = attempts.find(id);
        var gateway = gateway();
        if (!checkout.provider().equals(gateway.name())) {
            return;
        }
        if (Checkout.CHARGE.equals(checkout.kind()) && checkout.waiting()) {
            autopay.pursue(id);
        } else if (Checkout.CREATING.equals(checkout.status())) {
            attempts.change(id, (team, invoice, c) -> {
                if (Checkout.CREATING.equals(c.status())) {
                    c.stand(Checkout.FAILED, "the provider did not make a page");
                }
            });
        } else if (Checkout.RETURNING.equals(checkout.status())) {
            sendReturn(id);
        } else if (checkout.cancelWanted()) {
            withdraw(gateway, checkout);
        } else if (mayAsk(checkout)) {
            ask(checkout);
        }
    }

    private void retry(UUID id) {
        attempts.change(id, (team, invoice, c) -> c.askAgainAt(attempts.now().plus(Checkouts.SOON)));
    }

    private void withdraw(PaymentGateway gateway, Checkout checkout) {
        try {
            gateway.cancelLink(checkout.linkId());
            close(checkout.id(), Checkout.CANCELLED);
        } catch (PaymentGateway.Unreachable e) {
            retry(checkout.id());
            throw e;
        } catch (PaymentGateway.Rejected refused) {
            // Refused as it stands: paid meanwhile, or over already.
            PaymentGateway.LinkState state;
            try {
                state = gateway.link(checkout.linkId());
            } catch (PaymentGateway.Rejected | PaymentGateway.Unreachable e) {
                retry(checkout.id());
                throw e;
            }
            if (!state.payments().isEmpty()) {
                state.payments().forEach(money -> attempts.take(checkout.id(), money));
            } else if (state.status() != PaymentGateway.LinkStatus.OPEN) {
                close(checkout.id(), Checkout.CANCELLED);
            } else {
                retry(checkout.id());
            }
        }
    }
}
