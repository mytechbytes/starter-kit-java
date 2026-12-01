package com.mytechbytes.starterkit.billing.service;

import com.mytechbytes.starterkit.billing.BillingModule;
import com.mytechbytes.starterkit.billing.dto.BillingEvent;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.billing.repository.InvoiceRepository;
import com.mytechbytes.starterkit.billing.repository.PlanRepository;
import com.mytechbytes.starterkit.billing.repository.SubscriptionRepository;
import com.mytechbytes.starterkit.features.service.FeatureFlags;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Bills the periods that have begun and says which invoices are overdue. It can run any number of times, and several
 * at once: each subscription is held while it is billed, and a period has one invoice. While billing is switched off it
 * does nothing, and catches up when it is on again.
 */
@Service
public class BillingRun {

    private static final Logger LOG = LoggerFactory.getLogger(BillingRun.class);
    private static final int BATCH = 500;
    /** How many days before a trial ends its team is told. */
    private static final int TRIAL_NOTICE = 3;
    /** The most periods billed for one subscription at a time, after a long stop. */
    private static final int MOST_CAUGHT_UP = 36;

    private final SubscriptionRepository subscriptions;
    private final InvoiceRepository invoices;
    private final PlanRepository plans;
    private final SubscriptionService subscribing;
    private final InvoiceHolds holds;
    private final BillingTeams teams;
    private final BillingRecords records;
    private final FeatureFlags features;
    private final TransactionTemplate transaction;
    private final Clock clock;

    BillingRun(SubscriptionRepository subscriptions, InvoiceRepository invoices, PlanRepository plans,
            SubscriptionService subscribing, InvoiceHolds holds, BillingTeams teams, BillingRecords records,
            FeatureFlags features, TransactionTemplate transaction, Clock clock) {
        this.subscriptions = subscriptions;
        this.invoices = invoices;
        this.plans = plans;
        this.subscribing = subscribing;
        this.holds = holds;
        this.teams = teams;
        this.records = records;
        this.features = features;
        this.transaction = transaction;
        this.clock = clock;
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    /** Does what is due. One that fails does not stop the rest; the first failure is thrown at the end. */
    public void run() {
        if (!features.enabled(BillingModule.FLAG)) {
            return;
        }
        var failures = new ArrayList<RuntimeException>();
        each(subscriptions.due(today(), BATCH), this::renew, "renew subscription", failures);
        each(subscriptions.trialsEnding(today(), today().plusDays(TRIAL_NOTICE), BATCH), this::remind,
                "trial of subscription", failures);
        each(invoices.overdueUntold(today(), BATCH), this::warn, "overdue invoice", failures);
        if (!failures.isEmpty()) {
            throw failures.getFirst();
        }
    }

    private interface Task {
        void on(UUID id, UUID teamId);
    }

    private void each(List<Object[]> due, Task task, String what, List<RuntimeException> failures) {
        for (var row : due) {
            var id = (UUID) row[0];
            try {
                transaction.executeWithoutResult(status -> task.on(id, (UUID) row[1]));
            } catch (RuntimeException e) {
                LOG.error("billing run: {} {} failed", what, id, e);
                failures.add(e);
            }
        }
    }

    private void renew(UUID subscriptionId, UUID teamId) {
        var team = teams.hold(teamId).orElseThrow();
        if (team.deleted() || team.archived()) {
            return;
        }
        var subscription = subscriptions.findById(subscriptionId).orElseThrow();
        var planName = plans.findById(subscription.planId()).orElseThrow().name();
        for (var i = 0; i < MOST_CAUGHT_UP; i++) {
            if (!subscription.running() || subscription.periodEnd() == null
                    || subscription.periodEnd().isAfter(today())) {
                return;
            }
            var start = subscription.periodEnd();
            subscription.moveTo(start, Periods.end(subscription.interval(), subscription.startedOn(), start));
            subscribing.bill(team, subscription, planName);
        }
    }

    private void remind(UUID subscriptionId, UUID teamId) {
        var team = teams.hold(teamId).orElseThrow();
        var subscription = subscriptions.findById(subscriptionId).orElseThrow();
        if (subscription.toldOfTrial() || subscription.trialEndsOn() == null) {
            return;
        }
        subscription.toldOfTrial(clock.instant().truncatedTo(ChronoUnit.MICROS));
        records.tell(team, BillingEvent.TRIAL_ENDING, BillingRecords.billingPath(teamId),
                Map.of("Plan", plans.findById(subscription.planId()).orElseThrow().name(), "Price",
                        Money.format(subscription.priceMinor() - CouponService.discount(subscription),
                                subscription.currency()),
                        "Until", subscription.trialEndsOn().toString()));
    }

    private void warn(UUID invoiceId, UUID teamId) {
        var held = holds.hold(invoiceId);
        var invoice = held.invoice();
        if (!invoice.overdue(today()) || invoice.toldOverdue()) {
            return;
        }
        invoice.toldOverdue(clock.instant().truncatedTo(ChronoUnit.MICROS));
        records.tell(held.team(), BillingEvent.INVOICE_OVERDUE, BillingRecords.invoicePath(teamId, invoiceId),
                Map.of("Number", invoice.number(), "Amount", Money.format(invoice.outstanding(), invoice.currency()),
                        "Due", invoice.dueOn().toString()));
    }
}
