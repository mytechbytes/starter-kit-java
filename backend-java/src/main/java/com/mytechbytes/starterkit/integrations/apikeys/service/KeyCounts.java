package com.mytechbytes.starterkit.integrations.apikeys.service;

import java.time.Clock;
import java.util.UUID;

import com.mytechbytes.starterkit.integrations.apikeys.repository.ApiKeyRepository;
import com.mytechbytes.starterkit.teams.service.PlanCounts;
import org.springframework.stereotype.Component;

/** A team's live keys, for the limit a plan sets on them. */
@Component
class KeyCounts implements PlanCounts {

    private final ApiKeyRepository keys;
    private final Clock clock;

    KeyCounts(ApiKeyRepository keys, Clock clock) {
        this.keys = keys;
        this.clock = clock;
    }

    @Override
    public String limit() {
        return "apiKeys";
    }

    @Override
    public long of(UUID teamId) {
        return keys.live(teamId, clock.instant());
    }
}
