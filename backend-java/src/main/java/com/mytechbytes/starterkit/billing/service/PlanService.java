package com.mytechbytes.starterkit.billing.service;

import com.mytechbytes.starterkit.billing.dto.BillingMessage;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import com.mytechbytes.starterkit.billing.dto.BillingInputs;
import com.mytechbytes.starterkit.billing.entity.Plan;
import com.mytechbytes.starterkit.billing.repository.PlanRepository;
import com.mytechbytes.starterkit.common.access.Permissions;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.common.text.Text;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** The plans on offer. A plan is never removed: one no longer wanted stops being offered. */
@Service
@Transactional
public class PlanService {

    private static final Pattern CODE = Pattern.compile("[a-z0-9]+(-[a-z0-9]+)*");

    private final PlanRepository plans;
    private final Permissions permissions;
    private final BillingRecords records;
    private final JsonMapper json;
    private final Clock clock;

    PlanService(PlanRepository plans, Permissions permissions, BillingRecords records, JsonMapper json, Clock clock) {
        this.plans = plans;
        this.permissions = permissions;
        this.records = records;
        this.json = json;
        this.clock = clock;
    }

    public UUID create(UUID by, BillingInputs.Plan in) {
        permissions.require(by, "platform:billing.plan.create");
        var checked = new Checked(in);
        var code = Checks.trimmed(in.code());
        if (!CODE.matcher(code).matches() || code.length() > 40) {
            checked.problems.put("code", Text.of(BillingMessage.PLAN_CODE));
        }
        checked.require();
        // Two making the same code at once are settled by the database.
        if (plans.existsByCode(code)) {
            throw Checks.field("code", BillingMessage.PLAN_CODE_TAKEN);
        }
        var plan = new Plan(Ids.next(), code, clock.instant());
        checked.into(plan);
        plans.save(plan);
        records.record("billing.plan_created", "plan", plan.id(), null, "code", code, "priceMinor", in.priceMinor(),
                "currency", in.currency());
        return plan.id();
    }

    public void update(UUID by, UUID id, BillingInputs.Plan in) {
        permissions.require(by, "platform:billing.plan.update");
        var checked = new Checked(in);
        checked.require();
        var plan = plans.findById(id).orElseThrow(ApiException::notFound);
        checked.into(plan);
        records.record("billing.plan_updated", "plan", id, null, "priceMinor", in.priceMinor(), "currency",
                in.currency(), "active", in.active());
    }

    /** A plan as sent, tidied, with what is wrong with it. */
    private final class Checked {
        private final BillingInputs.Plan in;
        private final LinkedHashMap<String, Text> problems = new LinkedHashMap<>();
        private final String name;
        private final String description;
        private final List<String> features = new ArrayList<>();

        Checked(BillingInputs.Plan in) {
            this.in = in;
            name = Checks.trimmed(in.name());
            if (name.isEmpty() || Checks.longerThan(name, 60)) {
                problems.put("name", Text.of(Message.MAX_60_NAME));
            }
            description = Checks.trimmed(in.description());
            if (Checks.longerThan(description, 500)) {
                problems.put("description", BillingSettings.atMost(500));
            }
            if (in.priceMinor() < 0 || in.priceMinor() > Money.MOST) {
                problems.put("priceMinor", Text.of(BillingMessage.PRICE_NONE_OR_MORE));
            }
            if (Money.currency(in.currency()).isEmpty()) {
                problems.put("currency", Text.of(BillingMessage.CHOOSE_CURRENCY));
            }
            if (in.interval() == null
                    || !List.of(Periods.MONTHLY, Periods.YEARLY, Periods.ONCE).contains(in.interval())) {
                problems.put("interval", Text.of(BillingMessage.CHOOSE_INTERVAL));
            }
            for (var feature : in.features() == null ? List.<String>of() : in.features()) {
                var text = Checks.trimmed(feature);
                if (text.isEmpty()) {
                    continue;
                }
                if (Checks.longerThan(text, 100)) {
                    problems.put("features", Text.of(BillingMessage.EACH_AT_MOST_100));
                }
                features.add(text);
            }
            if (features.size() > 20) {
                problems.put("features", Text.of(BillingMessage.LIST_AT_MOST_20));
            }
            if (in.trialDays() < 0 || in.trialDays() > 365) {
                problems.put("trialDays", Text.of(BillingMessage.BILL_DAYS));
            } else if (in.trialDays() > 0 && (in.priceMinor() == 0 || Periods.ONCE.equals(in.interval()))) {
                problems.put("trialDays", Text.of(BillingMessage.TRIAL_NEEDS_REPEAT));
            }
            BillingLimits.check(limits(), "limits", problems);
        }

        void require() {
            if (!problems.isEmpty()) {
                throw ApiException.invalidInputs(problems);
            }
        }

        private java.util.Map<String, Integer> limits() {
            return in.limits() == null ? java.util.Map.of() : in.limits();
        }

        void into(Plan plan) {
            plan.offer(json.writeValueAsString(limits()), in.trialDays());
            plan.describe(name, description, in.priceMinor(), in.currency(), in.interval(),
                    json.writeValueAsString(features), in.active());
        }
    }
}
