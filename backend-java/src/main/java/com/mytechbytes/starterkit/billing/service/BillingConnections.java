package com.mytechbytes.starterkit.billing.service;

import com.mytechbytes.starterkit.features.service.FeatureFlags;
import com.mytechbytes.starterkit.billing.BillingModule;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.billing.repository.PlanRepository;
import com.mytechbytes.starterkit.billing.repository.SubscriptionRepository;
import com.mytechbytes.starterkit.features.dto.Choice;
import com.mytechbytes.starterkit.features.service.TeamPlans;
import com.mytechbytes.starterkit.teams.service.TeamEnding;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** What other parts of the application ask billing, and tell it. */
@Component
class BillingConnections implements TeamPlans, TeamEnding {

    private final SubscriptionRepository subscriptions;
    private final PlanRepository plans;
    // Asked for when first needed: billing itself asks whether features are on, and features ask for plans.
    private final SubscriptionService subscribing;

    // Asked for when first needed: whether a feature is on can depend on a team's plan.
    private final FeatureFlags features;

    BillingConnections(SubscriptionRepository subscriptions, PlanRepository plans,
            @Lazy SubscriptionService subscribing, @Lazy FeatureFlags features) {
        this.features = features;
        this.subscriptions = subscriptions;
        this.plans = plans;
        this.subscribing = subscribing;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UUID> planOf(UUID teamId) {
        // While billing is off, no team is on any plan.
        return !features.enabled(BillingModule.FLAG) ? Optional.empty()
                : subscriptions.running(teamId).map(s -> s.planId());
    }

    @Override
    @Transactional(readOnly = true)
    public List<Choice> plans() {
        return plans.inOrder().stream().map(p -> new Choice(p.id(), p.name())).toList();
    }

    @Override
    public void ended(UUID teamId) {
        subscribing.teamEnded(teamId);
    }
}
