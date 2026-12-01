package com.mytechbytes.starterkit.billing.service;

import com.mytechbytes.starterkit.common.modules.SampleRecords;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.billing.dto.BillingInputs;
import com.mytechbytes.starterkit.billing.dto.BillingFilter;
import com.mytechbytes.starterkit.billing.repository.PlanRepository;
import com.mytechbytes.starterkit.billing.repository.SubscriptionRepository;
import com.mytechbytes.starterkit.common.list.ListQuery;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Sample plans, and a sample team on one of them with an invoice partly paid. Nobody is told of any of it. */
@Service
@Transactional
public class BillingSample implements SampleRecords {

    private static final List<BillingInputs.Plan> PLANS = List.of(
            new BillingInputs.Plan("free", "Free", "For trying things out.", 0, "USD", "month", List.of(),
                    Map.of("members", 5), 0, true),
            new BillingInputs.Plan("team", "Team", "For a team at work.", 4900, "USD", "month",
                    List.of("Custom roles"), Map.of("members", 25), 0, true),
            new BillingInputs.Plan("business", "Business", "Paid by the year.", 49900, "USD", "year",
                    List.of("Unlimited members", "Priority support"), Map.of(), 0, true));

    private final PlanRepository plans;
    private final SubscriptionRepository subscriptions;
    private final PlanService planning;
    private final SubscriptionService subscribing;
    private final PaymentService paying;
    private final BillingReads reads;
    private final BillingRecords records;

    BillingSample(PlanRepository plans, SubscriptionRepository subscriptions, PlanService planning,
            SubscriptionService subscribing, PaymentService paying, BillingReads reads, BillingRecords records) {
        this.plans = plans;
        this.subscriptions = subscriptions;
        this.planning = planning;
        this.subscribing = subscribing;
        this.paying = paying;
        this.reads = reads;
        this.records = records;
    }

    /** Adds the plans that are missing and, if the team has never had a plan, puts it on one. */
    @Override
    public void add(UUID administrator, UUID teamId) {
        records.quietly(() -> {
            var ids = new java.util.HashMap<String, UUID>();
            plans.findAll().forEach(plan -> ids.put(plan.code(), plan.id()));
            for (var sample : PLANS) {
                if (!ids.containsKey(sample.code())) {
                    ids.put(sample.code(), planning.create(administrator, sample));
                }
            }
            var all = new BillingFilter(teamId, null, null, false, null, null, null);
            if (reads.subscriptions(all, new ListQuery(1, 1, "createdAt", false)).total() > 0) {
                return null;
            }
            subscribing.subscribe(administrator,
                    new BillingInputs.Subscribe(teamId, ids.get("team"), null, null, false));
            var open = new BillingFilter(teamId, null, null, false, "pending", null, null);
            reads.invoices(open, new ListQuery(1, 1, "createdAt", false)).items().stream().findFirst()
                    .ifPresent(invoice -> paying.record(administrator, invoice.id(),
                            new BillingInputs.Payment(2000, invoice.currency(),
                                    LocalDate.now(ZoneOffset.UTC).toString(), "SAMPLE-001", "", "paid",
                                    UUID.randomUUID())));
            return null;
        });
    }
}
