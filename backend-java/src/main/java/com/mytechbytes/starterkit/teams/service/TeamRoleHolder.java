package com.mytechbytes.starterkit.teams.service;

import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.notifications.dto.Event;
import com.mytechbytes.starterkit.rbac.service.TeamHolder;
import com.mytechbytes.starterkit.teams.repository.TeamMemberRepository;
import com.mytechbytes.starterkit.teams.repository.TeamRepository;
import org.springframework.stereotype.Component;

/** What changing a team's roles needs of teams. */
@Component
class TeamRoleHolder implements TeamHolder {

    private final TeamRepository teams;
    private final TeamMemberRepository members;
    private final TeamChanges changes;

    TeamRoleHolder(TeamRepository teams, TeamMemberRepository members, TeamChanges changes) {
        this.teams = teams;
        this.members = members;
        this.changes = changes;
    }

    @Override
    public void hold(UUID teamId) {
        teams.lock(teamId).orElseThrow(ApiException::notFound);
    }

    @Override
    public boolean roleInUse(UUID teamId, UUID roleId) {
        return members.roleInUse(teamId, roleId);
    }

    @Override
    public void permissionsChanged(UUID teamId, UUID roleId, String roleName) {
        var team = teams.findById(teamId).orElseThrow(ApiException::notFound);
        var editor = Principal.current().map(Principal::userId).orElse(null);
        for (var userId : members.holders(teamId, roleId)) {
            if (!userId.equals(editor)) {
                changes.tell(userId, Event.TEAM_PERMISSIONS_CHANGED, team, "/teams/" + teamId,
                        Map.of("Role", roleName));
            }
        }
    }
}
