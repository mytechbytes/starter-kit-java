package com.mytechbytes.starterkit.teams.service;

import java.util.UUID;

import com.mytechbytes.starterkit.rbac.service.TeamRoleLimit;
import org.springframework.stereotype.Component;

@Component
class TeamRoleRoom implements TeamRoleLimit {

    private final PlanLimits plans;

    TeamRoleRoom(PlanLimits plans) {
        this.plans = plans;
    }

    @Override
    public void room(UUID teamId, long have) {
        plans.room(teamId, "roles", have);
    }
}
