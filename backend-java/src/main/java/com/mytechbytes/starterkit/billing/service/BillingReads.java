package com.mytechbytes.starterkit.billing.service;

import com.mytechbytes.starterkit.billing.repository.CreditNoteRepository;
import com.mytechbytes.starterkit.billing.repository.CreditApplicationRepository;
import com.mytechbytes.starterkit.billing.repository.CouponRepository;
import com.mytechbytes.starterkit.billing.entity.CreditNote;
import com.mytechbytes.starterkit.billing.entity.Coupon;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.mytechbytes.starterkit.billing.dto.BillingFilter;
import com.mytechbytes.starterkit.billing.dto.BillingViews;
import com.mytechbytes.starterkit.billing.dto.Party;
import com.mytechbytes.starterkit.billing.entity.Invoice;
import com.mytechbytes.starterkit.billing.entity.Payment;
import com.mytechbytes.starterkit.billing.entity.Plan;
import com.mytechbytes.starterkit.billing.entity.Subscription;
import com.mytechbytes.starterkit.billing.repository.BillingQueries;
import com.mytechbytes.starterkit.billing.repository.InvoiceItemRepository;
import com.mytechbytes.starterkit.billing.repository.InvoiceRepository;
import com.mytechbytes.starterkit.billing.repository.PaymentRepository;
import com.mytechbytes.starterkit.billing.repository.PlanRepository;
import com.mytechbytes.starterkit.billing.repository.SubscriptionRepository;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.list.ListPage;
import com.mytechbytes.starterkit.common.list.ListQuery;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** What billing shows. Nothing here changes anything. */
@Service
@Transactional(readOnly = true)
public class BillingReads {

    private final PlanRepository plans;
    private final SubscriptionRepository subscriptions;
    private final InvoiceRepository invoices;
    private final InvoiceItemRepository lines;
    private final PaymentRepository payments;
    private final BillingQueries queries;
    private final JsonMapper json;
    private final Clock clock;
    private final CouponRepository coupons;
    private final CreditNoteRepository notes;
    private final CreditApplicationRepository applications;
    private final BillingLimits limits;
    private final OnlinePayments online;

    BillingReads(PlanRepository plans, SubscriptionRepository subscriptions, InvoiceRepository invoices,
            InvoiceItemRepository lines, PaymentRepository payments, BillingQueries queries, JsonMapper json,
            Clock clock, CouponRepository coupons, CreditNoteRepository notes,
            CreditApplicationRepository applications, BillingLimits limits, OnlinePayments online) {
        this.coupons = coupons;
        this.notes = notes;
        this.applications = applications;
        this.limits = limits;
        this.online = online;
        this.plans = plans;
        this.subscriptions = subscriptions;
        this.invoices = invoices;
        this.lines = lines;
        this.payments = payments;
        this.queries = queries;
        this.json = json;
        this.clock = clock;
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private static long number(Object value) {
        return value == null ? 0 : ((Number) value).longValue();
    }

    private BillingViews.Plan view(Plan plan, long subscribers) {
        return new BillingViews.Plan(plan.id(), plan.code(), plan.name(), plan.description(), plan.priceMinor(),
                plan.currency(), plan.interval(),
                json.readValue(plan.features(), new TypeReference<List<String>>() { }), limits.read(plan.limits()),
                plan.trialDays(), plan.active(),
                subscribers);
    }

    private Map<UUID, Long> subscribers() {
        return subscriptions.subscribers().stream()
                .collect(Collectors.toMap(row -> (UUID) row[0], row -> number(row[1])));
    }

    public List<BillingViews.Plan> plans() {
        var counts = subscribers();
        return plans.inOrder().stream().map(plan -> view(plan, counts.getOrDefault(plan.id(), 0L))).toList();
    }

    /** The plans a team can be put on, without saying how many are on each. */
    public List<BillingViews.Plan> offered() {
        return plans.inOrder().stream().filter(Plan::active).map(plan -> view(plan, 0)).toList();
    }

    public BillingViews.Plan plan(UUID id) {
        return view(plans.findById(id).orElseThrow(ApiException::notFound), subscribers().getOrDefault(id, 0L));
    }

    private BillingViews.Subscription view(Subscription s, String planName, String teamName) {
        return new BillingViews.Subscription(s.id(), s.teamId(), teamName, s.planId(), planName, s.status(),
                s.priceMinor(), s.currency(), s.interval(), s.startedOn(), s.periodStart(), s.periodEnd(),
                s.cancelledAt(), s.trialEndsOn(), s.couponCode(), s.discountBps(), s.discountMinor(),
                s.discountLeft());
    }

    /** The team's plan, or null. */
    public BillingViews.Subscription running(UUID teamId) {
        return subscriptions.running(teamId)
                .map(s -> view(s, plans.findById(s.planId()).orElseThrow().name(), "")).orElse(null);
    }

    public ListPage<BillingViews.Subscription> subscriptions(BillingFilter filter, ListQuery query) {
        var found = queries.subscriptions(filter, query);
        var byId = byId(subscriptions.findAllById(ids(found.rows())), Subscription::id);
        return ListPage.of(found.rows().stream()
                .map(row -> view(byId.get((UUID) row[0]), (String) row[1], (String) row[2])).toList(), found.total(),
                query);
    }

    private static List<UUID> ids(List<Object[]> rows) {
        return rows.stream().map(row -> (UUID) row[0]).toList();
    }

    private static <T> Map<UUID, T> byId(List<T> found, Function<T, UUID> id) {
        return found.stream().collect(Collectors.toMap(id, Function.identity()));
    }

    private BillingViews.Invoice view(Invoice i, String teamName, long awaited) {
        return new BillingViews.Invoice(i.id(), i.number(), i.teamId(), teamName, i.status(), i.overdue(today()),
                i.currency(), i.subtotalMinor(), i.discountMinor(), i.discountLabel(), i.taxLabel(), i.taxRateBps(),
                i.taxMinor(), i.totalMinor(), i.paidMinor(), i.refundedMinor(), awaited, i.creditedMinor(),
                i.outstanding(), i.issuedAt(), i.dueOn(),
                i.periodStart(), i.periodEnd(), i.createdAt());
    }

    public ListPage<BillingViews.Invoice> invoices(BillingFilter filter, ListQuery query) {
        var found = queries.invoices(filter, today(), query);
        var byId = byId(invoices.findAllById(ids(found.rows())), Invoice::id);
        return ListPage.of(found.rows().stream()
                .map(row -> view(byId.get((UUID) row[0]), (String) row[1], number(row[2]))).toList(), found.total(),
                query);
    }

    private Party party(String stored) {
        return json.readValue(stored, Party.class);
    }

    private List<BillingViews.TaxLine> taxLines(String stored) {
        return json.readValue(stored, new TypeReference<List<BillingViews.TaxLine>>() { });
    }

    private BillingViews.CreditNote view(CreditNote n) {
        return new BillingViews.CreditNote(n.id(), n.number(), n.totalMinor(), n.taxMinor(), n.forgivenMinor(),
                n.balanceMinor(), n.currency(), n.reason(), n.issuedAt());
    }

    /** A credit note, of one team or, when {@code teamId} is null, of any. */
    public BillingViews.Note note(UUID teamId, UUID id) {
        var n = notes.findById(id).filter(found -> teamId == null || found.teamId().equals(teamId))
                .orElseThrow(ApiException::notFound);
        var invoice = invoices.findById(n.invoiceId()).orElseThrow();
        return new BillingViews.Note(view(n), invoice.number(), n.subtotalMinor(), n.taxLabel(), n.taxRateBps(),
                taxLines(n.taxLines()), n.placeOfSupply(), n.taxCode(), party(n.billedTo()), party(n.billedFrom()));
    }

    public List<BillingViews.Coupon> coupons() {
        var uses = subscriptions.couponUses().stream()
                .collect(Collectors.toMap(row -> (UUID) row[0], row -> number(row[1])));
        return coupons.inOrder().stream().map(c -> view(c, uses.getOrDefault(c.id(), 0L))).toList();
    }

    public BillingViews.Coupon coupon(UUID id) {
        return view(coupons.findById(id).orElseThrow(ApiException::notFound), subscriptions.countByCouponId(id));
    }

    private BillingViews.Coupon view(Coupon c, long uses) {
        return new BillingViews.Coupon(c.id(), c.code(), c.description(), c.percentBps(), c.amountMinor(),
                c.currency(), c.periods(), c.maxUses(), c.validUntil(), c.active(), uses, c.createdAt());
    }

    private BillingViews.InvoiceDetail detail(Invoice invoice, boolean withPayments, boolean administrator) {
        var facts = queries.invoiceFacts(invoice.id());
        var items = lines.of(invoice.id()).stream().map(line -> new BillingViews.Item(line.description(),
                line.quantity(), line.unitAmountMinor(), line.amountMinor())).toList();
        List<BillingViews.Payment> money = null;
        if (withPayments) {
            money = page(new BillingFilter(invoice.teamId(), invoice.id(), null, false, null, null, null),
                    new ListQuery(1, 500, "createdAt", false), administrator).items();
        }
        return new BillingViews.InvoiceDetail(view(invoice, (String) facts[0], number(facts[1])), invoice.notes(),
                party(invoice.billedTo()), party(invoice.billedFrom()), items, money, false,
                taxLines(invoice.taxLines()), invoice.placeOfSupply(), invoice.taxCode(), invoice.taxNote(),
                notes.of(invoice.id()).stream().map(this::view).toList(),
                applications.of(invoice.id()).stream()
                        .map(row -> new BillingViews.Application((String) row[0], number(row[1]))).toList());
    }

    /** Any invoice, as an administrator sees it. */
    public BillingViews.InvoiceDetail invoice(UUID id, boolean withPayments) {
        return detail(invoices.findById(id).orElseThrow(ApiException::notFound), withPayments, true);
    }

    /**
     * A team's own invoice. Drafts, and other teams' invoices, are not there. {@code mayPay} says whether the reader
     * may pay: it is offered only where what is owed can be paid online.
     */
    public BillingViews.InvoiceDetail teamInvoice(UUID teamId, UUID id, boolean withPayments, boolean mayPay) {
        var invoice = invoices.findById(id).filter(i -> i.teamId().equals(teamId) && i.number() != null)
                .orElseThrow(ApiException::notFound);
        var found = detail(invoice, withPayments, false);
        var payable = mayPay && online.payable(invoice.outstanding() - payments.awaited(id), invoice.currency());
        return payable ? new BillingViews.InvoiceDetail(found.invoice(), found.notes(), found.billedTo(),
                found.billedFrom(), found.items(), found.payments(), true, found.taxLines(), found.placeOfSupply(),
                found.taxCode(), found.taxNote(), found.creditNotes(), found.appliedCredit()) : found;
    }

    private ListPage<BillingViews.Payment> page(BillingFilter filter, ListQuery query, boolean administrator) {
        var found = queries.payments(filter, query);
        var byId = byId(payments.findAllById(ids(found.rows())), Payment::id);
        return ListPage.of(found.rows().stream().map(row -> {
            var p = byId.get((UUID) row[0]);
            // Notes, reasons and who recorded it are the administrators' own.
            return new BillingViews.Payment(p.id(), p.invoiceId(), (String) row[1], p.teamId(), (String) row[2],
                    p.kind(), p.refundsPaymentId(), p.provider(), p.status(), p.amountMinor(), number(row[4]),
                    p.currency(), p.reference(), p.paidOn(), administrator ? p.notes() : "",
                    administrator ? p.cancelReason() : "", administrator ? (String) row[3] : "", p.createdAt());
        }).toList(), found.total(), query);
    }

    public ListPage<BillingViews.Payment> payments(BillingFilter filter, ListQuery query,
            boolean administrator) {
        return page(filter, query, administrator);
    }

    public BillingViews.Payment payment(UUID id) {
        return page(new BillingFilter(null, null, id, false, null, null, null),
                new ListQuery(1, 1, "createdAt", false), true).items().stream().findFirst()
                .orElseThrow(ApiException::notFound);
    }

    private static long whole(Object value) {
        return value == null ? 0 : ((BigDecimal) value).longValueExact();
    }

    /** Of one team, or of all when {@code teamId} is null; received counts from {@code since}. */
    public List<BillingViews.Balance> balances(UUID teamId, LocalDate since) {
        return queries.balances(teamId, today(), since).stream().map(row -> new BillingViews.Balance((String) row[0],
                whole(row[1]), whole(row[2]), whole(row[3]))).toList();
    }

    public List<BillingViews.Balance> recentBalances() {
        return balances(null, today().minusDays(30));
    }

    /** A team's page: its plan, and for those who may read invoices, what it owes and has paid this year. */
    public BillingViews.TeamSummary teamSummary(UUID teamId, boolean readsInvoices) {
        return new BillingViews.TeamSummary(running(teamId),
                readsInvoices ? balances(teamId, today().withDayOfYear(1)) : null, limits.usage(teamId),
                readsInvoices ? notes.credits(teamId).stream()
                        .map(row -> new BillingViews.Credit((String) row[0], whole(row[1]))).toList() : null);
    }

    public ListPage<BillingViews.Customer> customers(String search, ListQuery query) {
        var found = queries.customers(search, query);
        return ListPage.of(found.rows().stream().map(row -> new BillingViews.Customer((UUID) row[0], (String) row[1],
                (String) row[2], (String) row[3], (UUID) row[4])).toList(), found.total(), query);
    }
}
