package com.mytechbytes.starterkit.integrations.webhooks.service;

import java.util.UUID;

import com.mytechbytes.starterkit.integrations.webhooks.repository.WebhookRepository;
import com.mytechbytes.starterkit.teams.service.PlanCounts;
import org.springframework.stereotype.Component;

/** A team's webhooks, for the limit a plan sets on them. */
@Component
class WebhookCounts implements PlanCounts {

    private final WebhookRepository webhooks;

    WebhookCounts(WebhookRepository webhooks) {
        this.webhooks = webhooks;
    }

    @Override
    public String limit() {
        return "webhooks";
    }

    @Override
    public long of(UUID teamId) {
        return webhooks.countByTeamId(teamId);
    }
}
