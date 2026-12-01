package com.mytechbytes.starterkit.features.service;

import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Fallback;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.features.dto.Choice;

/** Without a module that keeps plans, there are none, and no team is on any. */
@Component
@Fallback
class NoPlans implements TeamPlans {

    @Override
    public Optional<UUID> planOf(UUID teamId) {
        return Optional.empty();
    }

    @Override
    public List<Choice> plans() {
        return List.of();
    }
}
