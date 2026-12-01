package com.mytechbytes.starterkit.teams.service;

import java.util.LinkedHashMap;
import java.util.UUID;

import com.mytechbytes.starterkit.rbac.service.RoleService;
import com.mytechbytes.starterkit.users.service.PersonalData;
import org.springframework.stereotype.Component;

/** What a copy of a person's data holds of their teams. */
@Component
class TeamPersonalData implements PersonalData {

    private final TeamService teams;
    private final RoleService roles;

    TeamPersonalData(TeamService teams, RoleService roles) {
        this.teams = teams;
        this.roles = roles;
    }

    @Override
    public String section() {
        return "teams";
    }

    @Override
    public Object of(UUID userId) {
        var memberships = teams.membershipsOf(userId);
        var held = roles.rolesOfMembers(memberships.stream().map(m -> m.memberId()).toList());
        var joined = teams.joinedAt(userId);
        return memberships.stream().map(membership -> {
            var out = new LinkedHashMap<String, Object>();
            out.put("name", membership.name());
            var role = held.get(membership.teamId());
            out.put("role", role == null ? "" : role.name());
            out.put("joinedAt", joined.get(membership.memberId()));
            out.put("archivedAt", membership.archivedAt());
            return out;
        }).toList();
    }
}
