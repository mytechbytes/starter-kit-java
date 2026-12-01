package com.mytechbytes.starterkit.billing.service;

import com.mytechbytes.starterkit.billing.dto.BillingEvent;
import com.mytechbytes.starterkit.billing.dto.BillingMessage;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

import com.mytechbytes.starterkit.billing.dto.BillingViews;
import com.mytechbytes.starterkit.billing.entity.Checkout;
import com.mytechbytes.starterkit.billing.entity.PaymentMethod;
import com.mytechbytes.starterkit.billing.repository.CheckoutRepository;
import com.mytechbytes.starterkit.billing.repository.InvoiceRepository;
import com.mytechbytes.starterkit.billing.repository.PaymentMethodRepository;
import com.mytechbytes.starterkit.billing.repository.PaymentRepository;
import com.mytechbytes.starterkit.common.access.Permissions;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.common.text.Text;
import com.mytechbytes.starterkit.billing.gateway.OnlineAccounts;
import com.mytechbytes.starterkit.billing.gateway.PaymentGateway;
import com.mytechbytes.starterkit.billing.gateway.RecurringGateway;
import com.mytechbytes.starterkit.users.service.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Automatic payment: a team saves a card on the provider's own page, a small payment proves it and is given back, and
 * the plan's invoices are then charged to it, up to the limit the team chose.
 */
@Service
public class Autopay {

    private static final Logger LOG = LoggerFactory.getLogger(Autopay.class);

    /** The small payment that proves a card: one rupee. */
    private static final long PROOF = 100;
    private static final long MOST_MANDATE = 100_000_000;
    private static final Duration MANDATE_LIFE = Duration.ofHours(24);
    private static final Duration CREATING_LIMIT = Duration.ofMinutes(2);
    private static final Duration MANDATE_CHECK = Duration.ofMinutes(5);
    private static final Duration CARD_CHECK = Duration.ofHours(24);
    private static final Duration CHARGE_CHECK = Duration.ofHours(1);
    private static final Duration ASK_AGAIN = Duration.ofMinutes(15);
    private static final Duration CHARGE_RETRY = Duration.ofHours(24);
    private static final Duration CHECK_PAUSE = Duration.ofSeconds(3);
    private static final int ATTEMPTS = 3;
    /** Kept while the provider is being asked to charge, so that nobody else asks. */
    private static final String ASKING = "asking";
    private static final Pattern CONTACT = Pattern.compile("\\+?[0-9]{8,15}");

    private final PaymentMethodRepository methods;
    private final CheckoutRepository checkouts;
    private final InvoiceRepository invoices;
    private final PaymentRepository payments;
    private final Checkouts attempts;
    private final CardCharges charges;
    private final InvoiceHolds holds;
    private final BillingTeams teams;
    private final BillingRecords records;
    private final OnlineAccounts accounts;
    private final UserService users;
    private final Permissions permissions;
    private final TransactionTemplate transaction;

    Autopay(PaymentMethodRepository methods, CheckoutRepository checkouts, InvoiceRepository invoices,
            PaymentRepository payments, Checkouts attempts, CardCharges charges, InvoiceHolds holds,
            BillingTeams teams, BillingRecords records, OnlineAccounts accounts, UserService users,
            Permissions permissions, TransactionTemplate transaction) {
        this.methods = methods;
        this.checkouts = checkouts;
        this.invoices = invoices;
        this.payments = payments;
        this.attempts = attempts;
        this.charges = charges;
        this.holds = holds;
        this.teams = teams;
        this.records = records;
        this.accounts = accounts;
        this.users = users;
        this.permissions = permissions;
        this.transaction = transaction;
    }

    private static BillingViews.Method shown(PaymentMethod m, boolean mayChange) {
        // The page to save the card on is for those who may change it.
        return new BillingViews.Method(m.status(), m.label(), m.maxMinor(), m.currency(), mayChange ? m.url() : "",
                m.note());
    }

    /** A team's card, and the one being set up, if any. */
    public BillingViews.Autopay of(UUID teamId, boolean mayChange) {
        var found = methods.of(teamId); // newest first
        var active = found.stream().filter(m -> PaymentMethod.ACTIVE.equals(m.status())).findFirst();
        var waiting = found.stream().limit(1)
                .filter(m -> m.waiting() || PaymentMethod.FAILED.equals(m.status())).findFirst();
        return new BillingViews.Autopay(accounts.recurring().isPresent(),
                active.map(m -> shown(m, mayChange)).orElse(null),
                waiting.map(m -> shown(m, mayChange)).orElse(null));
    }

    /** Begins saving a card, and returns the provider's page to do it on. */
    public String start(UUID by, UUID teamId, String contact, long max) {
        permissions.requireInTeam(by, teamId, "team:billing.details.update");
        var provider = accounts.recurring()
                .orElseThrow(() -> Checks.conflict(BillingMessage.AUTOPAY_NOT_SET_UP));
        var number = Checks.trimmed(contact).replace(" ", "").replace("-", "");
        var problems = new java.util.LinkedHashMap<String, Text>();
        if (!CONTACT.matcher(number).matches()) {
            problems.put("contact", Text.of(BillingMessage.CONTACT_FORM));
        }
        if (max < PROOF || max > MOST_MANDATE) {
            problems.put("maxAmountMinor", Text.of(BillingMessage.MANDATE_RANGE));
        }
        if (!problems.isEmpty()) {
            throw ApiException.invalidInputs(problems);
        }
        var payer = users.find(by).orElseThrow(ApiException::unauthorized);
        if (payer.email() == null || payer.email().isEmpty()) {
            throw Checks.conflict(BillingMessage.EMAIL_FOR_PROVIDER);
        }
        var id = Ids.next();
        var now = attempts.now();
        var expires = now.plus(MANDATE_LIFE);
        var teamName = transaction.execute(status -> {
            var team = teams.hold(teamId).orElseThrow(ApiException::notFound);
            if (team.archived() || team.deleted()) {
                throw Checks.conflict(BillingMessage.BILL_TEAM_ARCHIVED);
            }
            for (var other : methods.of(teamId)) {
                if (!other.waiting()) {
                    continue;
                }
                if (PaymentMethod.CREATING.equals(other.status())
                        && other.createdAt().plus(CREATING_LIMIT).isAfter(now)) {
                    throw Checks.conflict(BillingMessage.CARD_SETTING_UP);
                }
                other.discard(now);
            }
            // Written before the new one: a team has one being set up at most.
            methods.flush();
            methods.saveAndFlush(new PaymentMethod(id, new PaymentMethod.Request(teamId, provider.name(), max, "INR",
                    payer.displayName(), payer.email(), number, by), expires, now.plus(CREATING_LIMIT), now));
            records.record("billing.autopay_started", "payment_method", id, teamId, "maxAmountMinor", max);
            return team.name();
        });
        RecurringGateway.Mandate mandate = null;
        RuntimeException failed = null;
        try {
            mandate = provider.createMandate(new RecurringGateway.MandateRequest(id.toString(), payer.displayName(),
                    payer.email(), number, "Automatic payment for " + teamName, PROOF, max, "INR", expires));
        } catch (PaymentGateway.Rejected | PaymentGateway.Unreachable e) {
            failed = e;
        }
        var made = mandate;
        var url = new String[] {""};
        change(id, (team, method) -> {
            if (!PaymentMethod.CREATING.equals(method.status())) {
                url[0] = method.url();
                return;
            }
            if (made == null) {
                method.fail("the provider did not make a page");
            } else {
                method.made(made.id(), made.url(), made.customerId(), attempts.now().plus(MANDATE_CHECK));
                url[0] = made.url();
            }
        });
        if (failed != null) {
            LOG.error("could not make a page to save a card: {}", failed.getMessage());
            throw ApiException.providerAway(BillingMessage.PROVIDER_AWAY);
        }
        return url[0];
    }

    private interface Work {
        void on(BillingTeam team, PaymentMethod method);
    }

    private void change(UUID id, Work work) {
        transaction.executeWithoutResult(status -> {
            var team = teams.hold(methods.teamOf(id).orElseThrow(ApiException::notFound)).orElseThrow();
            work.on(team, methods.findById(id).orElseThrow());
        });
    }

    /** Asks the provider about the card being set up, at most every few seconds. */
    public void check(UUID teamId) {
        methods.of(teamId).stream().limit(1).filter(PaymentMethod::waiting)
                .filter(m -> m.checkedAt() == null || m.checkedAt().plus(CHECK_PAUSE).isBefore(attempts.now()))
                .findFirst().ifPresent(m -> lookQuietly(m.id()));
    }

    private void lookQuietly(UUID id) {
        try {
            look(id);
        } catch (RuntimeException e) {
            LOG.warn("could not ask about a saved card {}: {}", id, e.getMessage());
        }
    }

    public void remove(UUID by, UUID teamId) {
        permissions.requireInTeam(by, teamId, "team:billing.details.update");
        var going = transaction.execute(status -> {
            teams.hold(teamId).orElseThrow(ApiException::notFound);
            var found = forget(teamId);
            if (found.isEmpty()) {
                throw Checks.conflict(BillingMessage.NO_AUTOPAY);
            }
            records.record("billing.autopay_removed", "team", teamId, teamId);
            return found;
        });
        going.forEach(this::lookQuietly);
    }

    /** Within a change that holds the team: its cards are no longer charged, and are to be removed at the provider. */
    List<UUID> forget(UUID teamId) {
        var going = new ArrayList<UUID>();
        var now = attempts.now();
        for (var method : methods.of(teamId)) {
            if (PaymentMethod.REMOVING.equals(method.status()) || PaymentMethod.REMOVED.equals(method.status())) {
                continue;
            }
            method.discard(now);
            going.add(method.id());
        }
        checkouts.withdrawCharges(teamId);
        return going;
    }

    // Tries again later, if the card still stands as it did.
    private void later(PaymentMethod was, Duration after) {
        change(was.id(), (team, method) -> {
            if (method.status().equals(was.status())) {
                var now = attempts.now();
                method.checkAgain(now, now.plus(after));
            }
        });
    }

    private void fail(PaymentMethod was, String why) {
        change(was.id(), (team, method) -> {
            if (!method.status().equals(was.status())) {
                return;
            }
            var inUse = PaymentMethod.ACTIVE.equals(method.status());
            method.fail(why);
            checkouts.withdrawCharges(method.teamId());
            records.record("billing.autopay_failed", "payment_method", method.id(), method.teamId(), "why", why);
            if (inUse) {
                records.tell(team, BillingEvent.AUTOPAY_ENDED, BillingRecords.billingPath(method.teamId()),
                        Map.of("Card", method.label()));
            }
        });
    }

    /** Takes a card one step further, by what the provider says of it. */
    void look(UUID id) {
        var method = methods.findById(id).orElseThrow();
        var provider = accounts.recurring().filter(p -> p.name().equals(method.provider())).orElse(null);
        if (provider == null) {
            return;
        }
        try {
            switch (method.status()) {
                case PaymentMethod.CREATING -> fail(method, "the provider did not make a page");
                case PaymentMethod.PENDING -> pending(provider, method);
                case PaymentMethod.ACTIVE -> active(provider, method);
                case PaymentMethod.REMOVING -> removing(provider, method);
                default -> { }
            }
        } catch (PaymentGateway.Rejected | PaymentGateway.Unreachable e) {
            later(method, Checkouts.SOON);
            throw e;
        }
    }

    private void pending(RecurringGateway provider, PaymentMethod method) {
        var state = provider.mandate(method.linkId());
        var over = method.expiresAt().plus(MANDATE_LIFE).isBefore(attempts.now());
        var gone = state.status() == PaymentGateway.LinkStatus.EXPIRED
                || state.status() == PaymentGateway.LinkStatus.CANCELLED;
        if (gone || (state.status() != PaymentGateway.LinkStatus.PAID || state.paymentId().isEmpty()) && over) {
            fail(method, "the page to save the card ran out");
            return;
        }
        if (state.status() != PaymentGateway.LinkStatus.PAID || state.paymentId().isEmpty()) {
            later(method, MANDATE_CHECK);
            return;
        }
        var cardId = provider.paymentCard(state.paymentId());
        if (cardId.isEmpty()) {
            later(method, MANDATE_CHECK);
            return;
        }
        var card = provider.card(method.customerId(), cardId);
        if (card.status() == RecurringGateway.CardStatus.REFUSED) {
            fail(method, "the bank did not agree to automatic payment");
            return;
        }
        change(method.id(), (team, held) -> {
            if (!PaymentMethod.PENDING.equals(held.status())) {
                return;
            }
            var now = attempts.now();
            held.proved(cardId, state.paymentId(), card.label().isEmpty() ? "Card" : card.label(), now);
            if (card.status() != RecurringGateway.CardStatus.READY) {
                held.checkAt(now.plus(MANDATE_CHECK));
                return;
            }
            methods.of(held.teamId()).stream()
                    .filter(old -> !old.id().equals(held.id()) && PaymentMethod.ACTIVE.equals(old.status()))
                    .forEach(old -> old.replaced(now));
            // The old one first: a team has one card in use at most.
            methods.flush();
            held.activate(now);
            records.record("billing.autopay_on", "payment_method", held.id(), held.teamId(), "card", held.label());
            records.tell(team, BillingEvent.AUTOPAY_ON, BillingRecords.billingPath(held.teamId()),
                    Map.of("Card", held.label(), "Amount", Money.format(held.maxMinor(), held.currency())));
        });
    }

    private void active(RecurringGateway provider, PaymentMethod method) {
        if (!method.proofId().isEmpty() && !method.proofReturned()) {
            var refund = attempts.refundOf(provider, method.proofId(), PROOF, method.id());
            if (refund.status() == PaymentGateway.RefundStatus.FAILED) {
                LOG.error("could not give back what proved a card: method {}, payment {}", method.id(),
                        method.proofId());
            }
            change(method.id(), (team, held) -> {
                var now = attempts.now();
                held.proofGivenBack();
                held.checkAgain(now, now.plus(CARD_CHECK));
            });
            return;
        }
        if (provider.card(method.customerId(), method.cardId()).status() == RecurringGateway.CardStatus.REFUSED) {
            fail(method, "the card can no longer be charged");
            return;
        }
        later(method, CARD_CHECK);
    }

    // Gives back the proof if it was not, and forgets the card at the provider; a card still being saved is waited for.
    private void removing(RecurringGateway provider, PaymentMethod method) {
        var cardId = method.cardId();
        var proofId = method.proofId();
        var returned = method.proofReturned();
        if (cardId.isEmpty() && method.linkId() != null) {
            var state = provider.mandate(method.linkId());
            if (state.status() == PaymentGateway.LinkStatus.PAID && !state.paymentId().isEmpty()) {
                cardId = provider.paymentCard(state.paymentId());
                if (cardId.isEmpty()) {
                    later(method, MANDATE_CHECK);
                    return;
                }
                proofId = state.paymentId();
            } else if (state.status() == PaymentGateway.LinkStatus.OPEN
                    && attempts.now().isBefore(method.expiresAt())) {
                later(method, MANDATE_CHECK);
                return;
            }
        }
        if (!proofId.isEmpty() && !returned) {
            attempts.refundOf(provider, proofId, PROOF, method.id());
            returned = true;
        }
        if (!cardId.isEmpty()) {
            try {
                provider.forgetCard(method.customerId(), cardId);
            } catch (PaymentGateway.Rejected e) {
                LOG.info("the card was not there to forget: {}", e.getMessage());
            }
        }
        var found = cardId;
        var proof = proofId;
        var gaveBack = returned;
        change(method.id(), (team, held) -> {
            if (PaymentMethod.REMOVING.equals(held.status())) {
                held.removed(found, proof, gaveBack);
            }
        });
    }

    // --- Charging.

    private void checkLater(UUID id, Duration after) {
        attempts.change(id, (team, invoice, checkout) -> {
            var now = attempts.now();
            checkout.checked(now);
            checkout.askAgainAt(now.plus(after));
        });
    }

    // Whether a charge not yet asked for should no longer be: the card is gone, or less is owed. If so it is given up.
    private boolean stale(Checkout checkout, PaymentMethod method) {
        var invoice = invoices.findById(checkout.invoiceId()).orElseThrow();
        if (PaymentMethod.ACTIVE.equals(method.status())
                && invoice.outstanding() - payments.awaited(invoice.id()) >= checkout.amountMinor()) {
            return false;
        }
        attempts.change(checkout.id(), (team, held, c) -> {
            if (c.waiting() && c.askedPaymentId().isEmpty()) {
                c.stand(Checkout.CANCELLED, "no longer to be charged");
            }
        });
        return true;
    }

    private static RecurringGateway.ChargeRequest request(Checkout c, PaymentMethod m, String invoiceNumber) {
        return new RecurringGateway.ChargeRequest(c.id().toString(), c.amountMinor(), c.currency(), m.customerId(),
                m.cardId(), m.payerName(), m.payerEmail(), m.contact(), "Invoice " + invoiceNumber);
    }

    /**
     * Takes a charge one step further: makes its order, asks for the money once, and then learns what became of it. An
     * answer that never arrives is asked about again, and never charged a second time while it may still succeed.
     */
    void pursue(UUID id) {
        var checkout = attempts.find(id);
        var provider = accounts.recurring().filter(p -> p.name().equals(checkout.provider())).orElse(null);
        if (!checkout.waiting() || provider == null) {
            return;
        }
        var method = methods.findById(checkout.methodId()).orElseThrow();
        var number = invoices.findById(checkout.invoiceId()).orElseThrow().number();
        var order = checkout.linkId();
        if (order == null) {
            if (stale(checkout, method)) {
                return;
            }
            try {
                order = provider.createOrder(request(checkout, method, number));
            } catch (PaymentGateway.Rejected e) {
                chargeFailed(id, e.getMessage());
                return;
            } catch (PaymentGateway.Unreachable e) {
                checkLater(id, Checkouts.SOON);
                throw e;
            }
            var made = order;
            var now = attempts.change(id, (team, invoice, c) -> {
                if (Checkout.CREATING.equals(c.status())) {
                    c.ordered(made);
                }
            });
            order = now.linkId();
            if (order == null) {
                return;
            }
        }
        List<RecurringGateway.OrderPayment> found;
        try {
            found = provider.orderPayments(order);
        } catch (PaymentGateway.Rejected | PaymentGateway.Unreachable e) {
            checkLater(id, Checkouts.SOON);
            throw e;
        }
        var failure = "";
        var trying = false;
        for (var payment : found) {
            if (payment.captured()) {
                attempts.take(id, payment.money());
                return;
            }
            if (payment.failed()) {
                failure = Objects.toString(payment.reason(), "");
            } else {
                trying = true;
            }
        }
        var current = attempts.find(id);
        if (trying) {
            checkLater(id, CHARGE_CHECK);
        } else if (!found.isEmpty()) {
            chargeFailed(id, failure);
        } else if (!current.askedPaymentId().isEmpty() && !current.askedPaymentId().equals(ASKING)) {
            checkLater(id, CHARGE_CHECK);
        } else {
            ask(provider, current, method, order, number);
        }
    }

    private void ask(RecurringGateway provider, Checkout checkout, PaymentMethod method, String order,
            String number) {
        var id = checkout.id();
        if (checkout.askedPaymentId().isEmpty() && stale(checkout, method) || !claim(id)) {
            return;
        }
        String payment;
        try {
            payment = provider.charge(order, request(checkout, method, number));
        } catch (PaymentGateway.Rejected e) {
            chargeFailed(id, e.getMessage());
            return;
        } catch (PaymentGateway.Unreachable e) {
            attempts.change(id, (team, invoice, c) -> c.askAgainAt(attempts.now().plus(Checkouts.SOON)));
            throw e;
        }
        attempts.change(id, (team, invoice, c) -> {
            var now = attempts.now();
            c.asked(payment);
            c.checked(now);
            c.askAgainAt(now.plus(CHARGE_CHECK));
        });
    }

    // Only one asks for the money: whoever marks the charge first.
    private boolean claim(UUID id) {
        var claimed = new boolean[1];
        attempts.change(id, (team, invoice, c) -> {
            var now = attempts.now();
            var free = c.askedPaymentId().isEmpty() || c.askedPaymentId().equals(ASKING) && c.checkedAt() != null
                    && !c.checkedAt().plus(ASK_AGAIN).isAfter(now);
            if (Checkout.OPEN.equals(c.status()) && free) {
                c.asked(ASKING);
                c.checked(now);
                claimed[0] = true;
            }
            c.askAgainAt(now.plus(Checkouts.SOON));
        });
        return claimed[0];
    }

    private void chargeFailed(UUID id, String why) {
        LOG.warn("an automatic charge failed: checkout {}: {}", id, why);
        var again = new boolean[1];
        var failed = attempts.change(id, (team, invoice, c) -> {
            if (!c.waiting()) {
                return;
            }
            c.stand(Checkout.FAILED, "the charge did not go through");
            records.record("billing.charge_failed", "checkout", id, c.teamId(), "invoice", invoice.number(),
                    "amountMinor", c.amountMinor(), "currency", c.currency(), "attempt", c.attempt());
            again[0] = c.attempt() < ATTEMPTS && invoice.outstanding() > 0;
            records.tell(team, BillingEvent.AUTOPAY_FAILED, BillingRecords.invoicePath(c.teamId(), c.invoiceId()),
                    Map.of("Number", invoice.number(), "Amount", Money.format(c.amountMinor(), c.currency())));
        });
        if (!again[0]) {
            return;
        }
        transaction.executeWithoutResult(status -> {
            var held = holds.hold(failed.invoiceId());
            var method = methods.findById(failed.methodId()).orElseThrow();
            if (PaymentMethod.ACTIVE.equals(method.status())) {
                charges.insert(held.invoice(), method, failed.amountMinor(), failed.attempt() + 1,
                        attempts.now().plus(CHARGE_RETRY));
            }
        });
    }

    // --- News.

    void cardNews(String provider, String linkId, String cardId) {
        methods.named(provider, linkId, cardId).stream().findFirst().ifPresent(this::lookQuietly);
    }

    void chargeNews(String provider, String orderId) {
        checkouts.findByProviderAndLinkId(provider, orderId).filter(c -> Checkout.CHARGE.equals(c.kind()))
                .ifPresent(c -> {
                    try {
                        pursue(c.id());
                    } catch (RuntimeException e) {
                        LOG.warn("could not ask about a charge {}: {}", c.id(), e.getMessage());
                    }
                });
    }
}
