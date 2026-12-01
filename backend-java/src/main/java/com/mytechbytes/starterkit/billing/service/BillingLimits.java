package com.mytechbytes.starterkit.billing.service;

import com.mytechbytes.starterkit.common.text.Sentence;
import com.mytechbytes.starterkit.billing.BillingModule;
import com.mytechbytes.starterkit.billing.dto.BillingMessage;
import com.mytechbytes.starterkit.teams.service.PlanCounts;
import org.springframework.beans.factory.ObjectProvider;
import java.util.HashMap;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.admin.service.PlatformSettings;
import com.mytechbytes.starterkit.billing.dto.BillingViews;
import com.mytechbytes.starterkit.billing.repository.BillingQueries;
import com.mytechbytes.starterkit.billing.repository.PlanRepository;
import com.mytechbytes.starterkit.billing.repository.SubscriptionRepository;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.text.Text;
import com.mytechbytes.starterkit.features.service.FeatureFlags;
import com.mytechbytes.starterkit.teams.service.PlanLimits;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * What a team's plan lets it have: of the plan it is on, or the limits for teams on none. Nothing is limited while
 * billing is off. A team already over a limit keeps what it has, and can add no more.
 */
@Component
@Transactional
public class BillingLimits implements PlanLimits {

    static final String FREE = "billing_free_limits";
    private static final long MEGABYTE = 1 << 20;
    private static final String MEMBERS = "members";
    private static final String STORAGE = "storageMb";
    private static final String REQUESTS = "apiRequests";
    private static final int MOST = 100_000;

    private static final List<String> LIMITED = List.of(MEMBERS, "apiKeys", "webhooks", "roles", STORAGE, REQUESTS);
    private static final Map<String, Sentence> NO_ROOM = Map.of(MEMBERS, BillingMessage.NO_ROOM_MEMBERS, "apiKeys",
            BillingMessage.NO_ROOM_KEYS, "webhooks", BillingMessage.NO_ROOM_WEBHOOKS, "roles", BillingMessage.NO_ROOM_ROLES, STORAGE,
            BillingMessage.NO_ROOM_STORAGE, REQUESTS, BillingMessage.NO_REQUESTS_LEFT);

    private final SubscriptionRepository subscriptions;
    private final PlanRepository plans;
    private final BillingQueries queries;
    private final ObjectProvider<PlanCounts> counted;
    private final PlatformSettings platform;
    // Asked for when first needed: whether a feature is on can depend on a team's plan.
    private final FeatureFlags features;
    private final JsonMapper json;
    private final Clock clock;

    BillingLimits(SubscriptionRepository subscriptions, PlanRepository plans, BillingQueries queries,
            PlatformSettings platform, @Lazy FeatureFlags features, JsonMapper json, Clock clock,
            // Asked when needed: those who count may ask for limits themselves.
            ObjectProvider<PlanCounts> counted) {
        this.counted = counted;
        this.subscriptions = subscriptions;
        this.plans = plans;
        this.queries = queries;
        this.platform = platform;
        this.features = features;
        this.json = json;
        this.clock = clock;
    }

    /** Checks limits as sent, putting what is wrong under {@code prefix}. */
    static void check(Map<String, Integer> limits, String prefix, Map<String, Text> problems) {
        limits.forEach((name, most) -> {
            var top = switch (name) {
                case STORAGE -> 1_000_000;
                case REQUESTS -> 1_000_000_000;
                default -> MOST;
            };
            if (!NO_ROOM.containsKey(name)) {
                problems.put(prefix, Text.of(BillingMessage.NO_SUCH_LIMIT));
            } else if (name.equals(MEMBERS) && most != null && most < 1) {
                problems.put(prefix + "." + name, Text.of(BillingMessage.ONE_OR_MORE));
            } else if (most == null || most < 0 || most > top) {
                problems.put(prefix + "." + name, Text.of(BillingMessage.NUMBER_UP_TO,
                        Map.of("x", String.format(java.util.Locale.US, "%,d", top))));
            }
        });
    }

    Map<String, Integer> read(String stored) {
        return json.readValue(stored, new TypeReference<LinkedHashMap<String, Integer>>() { });
    }

    private Map<String, Integer> of(UUID teamId) {
        if (!features.enabled(BillingModule.FLAG)) {
            return Map.of();
        }
        return read(subscriptions.running(teamId)
                .map(s -> plans.findById(s.planId()).orElseThrow().limits())
                .orElseGet(() -> platform.raw(FREE)));
    }

    private static ApiException full(String what) {
        return ApiException.of(ErrorCode.CONFLICT, NO_ROOM.get(what));
    }

    @Override
    public void room(UUID teamId, String what, long have) {
        var most = of(teamId).get(what);
        if (most != null && have >= most) {
            throw full(what);
        }
    }

    @Override
    public void storageRoom(UUID teamId, long bytes) {
        var most = of(teamId).get(STORAGE);
        if (most != null && bytes > most * MEGABYTE) {
            throw full(STORAGE);
        }
    }

    private LocalDate month() {
        return LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC).withDayOfMonth(1);
    }

    /** Counts a request made with a team's key, and refuses it where the plan has none left this month. */
    @Override
    public void countRequest(UUID teamId) {
        if (!features.enabled(BillingModule.FLAG)) {
            return;
        }
        if (!queries.addRequest(teamId, month(), of(teamId).get(REQUESTS))) {
            var wait = Duration.between(clock.instant(),
                    month().plusMonths(1).atStartOfDay(ZoneOffset.UTC).toInstant());
            throw ApiException.limitReached(ErrorCode.PLAN_LIMIT, BillingMessage.NO_REQUESTS_LEFT, wait);
        }
    }

    /** What a team has of everything a plan can limit, and the most it may have. */
    @Transactional(readOnly = true)
    public List<BillingViews.Usage> usage(UUID teamId) {
        var limits = of(teamId);
        var counts = queries.usage(teamId, clock.instant());
        var used = new HashMap<String, Long>();
        counted.forEach(count -> used.put(count.limit(), count.of(teamId)));
        used.put(MEMBERS, ((Number) counts[0]).longValue());
        used.put("roles", ((Number) counts[1]).longValue());
        used.put(STORAGE, (((Number) counts[2]).longValue() + MEGABYTE - 1) / MEGABYTE);
        used.put(REQUESTS, queries.requests(teamId, month()));
        return LIMITED.stream()
                .map(what -> new BillingViews.Usage(what, used.getOrDefault(what, 0L), limits.get(what))).toList();
    }
}
