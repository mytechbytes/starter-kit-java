package com.mytechbytes.starterkit.teams.service;

import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Fallback;
import java.util.UUID;


/** Without a module that keeps plans, a team may have as many as the application allows anyone. */
@Component
@Fallback
class NoPlanLimits implements PlanLimits {

    @Override
    public void room(UUID teamId, String what, long have) {
        // no limit
    }
}
