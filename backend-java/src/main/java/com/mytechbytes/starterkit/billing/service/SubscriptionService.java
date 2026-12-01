package com.mytechbytes.starterkit.billing.service;

import com.mytechbytes.starterkit.billing.dto.BillingEvent;
import com.mytechbytes.starterkit.billing.dto.BillingMessage;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.billing.dto.BillingInputs;
import com.mytechbytes.starterkit.billing.entity.Invoice;
import com.mytechbytes.starterkit.billing.entity.InvoiceItem;
import com.mytechbytes.starterkit.billing.entity.Plan;
import com.mytechbytes.starterkit.billing.entity.Subscription;
import com.mytechbytes.starterkit.billing.repository.InvoiceItemRepository;
import com.mytechbytes.starterkit.billing.repository.InvoiceRepository;
import com.mytechbytes.starterkit.billing.repository.PlanRepository;
import com.mytechbytes.starterkit.billing.repository.SubscriptionRepository;
import com.mytechbytes.starterkit.common.access.Permissions;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.common.text.Text;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Putting a team on a plan, and ending that. */
@Service
@Transactional
public class SubscriptionService {

    /** How far back a plan may be said to have started. */
    private static final int BACKDATE = 31;
    private static final String UPDATE = "platform:billing.subscription.update";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH);

    private final SubscriptionRepository subscriptions;
    private final PlanRepository plans;
    private final InvoiceRepository invoices;
    private final InvoiceItemRepository lines;
    private final InvoiceService invoicing;
    private final BillingTeams teams;
    private final BillingSettings settings;
    private final BillingRecords records;
    private final Permissions permissions;
    private final Clock clock;
    private final CouponService coupons;
    private final CreditService credit;
    private final Autopay autopay;
    private final BillingDetailsService details;

    SubscriptionService(SubscriptionRepository subscriptions, PlanRepository plans, InvoiceRepository invoices,
            InvoiceItemRepository lines, InvoiceService invoicing, BillingTeams teams, BillingSettings settings,
            BillingRecords records, Permissions permissions, Clock clock, CouponService coupons, CreditService credit,
            Autopay autopay, BillingDetailsService details) {
        this.coupons = coupons;
        this.credit = credit;
        this.autopay = autopay;
        this.details = details;
        this.subscriptions = subscriptions;
        this.plans = plans;
        this.invoices = invoices;
        this.lines = lines;
        this.invoicing = invoicing;
        this.teams = teams;
        this.settings = settings;
        this.records = records;
        this.permissions = permissions;
        this.clock = clock;
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private java.time.Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private BillingTeam billable(UUID teamId) {
        var team = teamId == null ? null : teams.hold(teamId).orElse(null);
        if (team == null) {
            throw Checks.field("teamId", BillingMessage.BILL_CHOOSE_TEAM);
        }
        if (team.deleted()) {
            throw Checks.field("teamId", BillingMessage.BILL_TEAM_DELETED);
        }
        if (team.archived()) {
            throw Checks.field("teamId", BillingMessage.BILL_TEAM_ARCHIVED);
        }
        return team;
    }

    /** Puts a team on a plan, ending the one it was on, and issues the first invoice at once. */
    public UUID subscribe(UUID by, BillingInputs.Subscribe in) {
        permissions.require(by, UPDATE);
        var start = Checks.day("startsOn", in.startsOn());
        if (start == null) {
            start = today();
        } else if (start.isAfter(today()) || start.isBefore(today().minusDays(BACKDATE))) {
            var text = Text.of(BillingMessage.START_DAY, Map.of("backdate", BACKDATE));
            throw ApiException.invalidInputs(Map.of("startsOn", text));
        }
        var team = billable(in.teamId());
        var plan = (in.planId() == null ? java.util.Optional.<Plan>empty() : plans.findById(in.planId()))
                .filter(Plan::active).orElseThrow(() -> Checks.field("planId", BillingMessage.PLAN_NOT_OFFERED));
        var id = Ids.next();
        var running = subscriptions.running(team.id());
        if (running.isPresent()) {
            if (running.get().planId().equals(plan.id())) {
                throw Checks.conflict(BillingMessage.ON_THIS_PLAN);
            }
            running.get().cancel(now());
            records.record("billing.subscription_cancelled", "subscription", running.get().id(), team.id(),
                    "replacedBy", id.toString());
            // Written before the new one: a team has one running at most.
            subscriptions.flush();
        }
        var made = new Subscription(id, team.id(), plan, start, Periods.end(plan.interval(), start, start), by, now());
        // A team has one free trial, and none when it changes from another plan.
        if (plan.trialDays() > 0 && running.isEmpty() && !in.withoutTrial()
                && !subscriptions.existsByTeamIdAndTrialEndsOnIsNotNull(team.id())) {
            made.trial(start.plusDays(plan.trialDays()));
        }
        if (!Checks.trimmed(in.couponCode()).isEmpty()) {
            coupons.redeem(in.couponCode(), plan, made);
        }
        if (running.isPresent()) {
            credit.creditUnused(team, running.get(),
                    plans.findById(running.get().planId()).orElseThrow().name(), start);
        }
        var subscription = subscriptions.saveAndFlush(made);
        records.record("billing.subscription_started", "subscription", id, team.id(), "plan", plan.code(),
                "priceMinor", plan.priceMinor(), "currency", plan.currency(), "coupon", subscription.couponCode(),
                "trial", subscription.trialEndsOn() != null);
        var price = Money.format(plan.priceMinor(), plan.currency());
        if (!Periods.ONCE.equals(plan.interval())) {
            price += " a " + plan.interval();
        }
        var data = new LinkedHashMap<String, String>();
        data.put("Plan", plan.name());
        data.put("Price", price);
        if (subscription.trialEndsOn() != null) {
            data.put("Until", subscription.trialEndsOn().toString());
            records.tell(team, BillingEvent.TRIAL_STARTED, BillingRecords.billingPath(team.id()), data);
            return id;
        }
        records.tell(team, BillingEvent.SUBSCRIPTION_STARTED, BillingRecords.billingPath(team.id()), data);
        bill(team, subscription, plan.name());
        return id;
    }

    /** Issues the invoice for the subscription's current period, if it has none and costs anything. */
    void bill(BillingTeam team, Subscription subscription, String planName) {
        if (subscription.priceMinor() == 0
                || invoices.existsBySubscriptionIdAndPeriodStart(subscription.id(), subscription.periodStart())) {
            return;
        }
        var description = new StringBuilder(planName).append(" plan");
        if (subscription.periodEnd() != null) {
            description.append(", ").append(subscription.periodStart().format(DAY)).append(" to ")
                    .append(subscription.periodEnd().minusDays(1).format(DAY));
        }
        var rules = settings.get();
        var tax = rules.tax();
        var invoice = new Invoice(Ids.next(), team.id(),
                com.mytechbytes.starterkit.common.access.Principal.current().map(com.mytechbytes.starterkit.common.access.Principal::userId).orElse(null), now());
        invoice.covers(subscription.id(), subscription.periodStart(), subscription.periodEnd());
        var off = CouponService.discount(subscription);
        var assessed = TaxRules.assess(rules, details.of(team.id()), subscription.priceMinor() - off, tax.label(),
                tax.rateBps(), false);
        invoice.write(subscription.currency(), subscription.priceMinor(), off,
                off > 0 ? "Coupon " + subscription.couponCode() : "", invoicing.assessment(assessed), null, "");
        if (off > 0) {
            subscription.discounted();
        }
        // The instance that is kept up to date is the one saving hands back.
        invoice = invoices.saveAndFlush(invoice);
        lines.save(new InvoiceItem(Ids.next(), invoice.id(), 0, description.toString(), 1,
                subscription.priceMinor()));
        // The line is written before the invoice is issued: an issued invoice takes no more.
        lines.flush();
        invoicing.issue(team, invoice);
    }

    public void cancel(UUID by, UUID id) {
        permissions.require(by, UPDATE);
        var teamId = subscriptions.teamOf(id).orElseThrow(ApiException::notFound);
        var team = teams.hold(teamId).orElseThrow(ApiException::notFound);
        var subscription = subscriptions.findById(id).orElseThrow(ApiException::notFound);
        if (!subscription.running()) {
            throw Checks.conflict(BillingMessage.SUBSCRIPTION_ENDED);
        }
        subscription.cancel(now());
        records.record("billing.subscription_cancelled", "subscription", id, teamId);
        var data = new LinkedHashMap<String, String>();
        data.put("Plan", plans.findById(subscription.planId()).orElseThrow().name());
        records.tell(team, BillingEvent.SUBSCRIPTION_ENDED, BillingRecords.billingPath(teamId), data);
    }

    /** The team is archived or deleted: its plan ends with it, and nobody is told apart from that. */
    public void teamEnded(UUID teamId) {
        if (teams.hold(teamId).isEmpty()) {
            return;
        }
        autopay.forget(teamId);
        subscriptions.running(teamId).ifPresent(subscription -> {
            subscription.cancel(now());
            records.record("billing.subscription_cancelled", "subscription", subscription.id(), teamId, "teamEnded",
                    true);
        });
    }
}
