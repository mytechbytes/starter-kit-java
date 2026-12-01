package com.mytechbytes.starterkit.auth.service;

import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.auth.dto.Responses;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.rbac.dto.RoleView;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import com.mytechbytes.starterkit.security.service.SessionService;
import com.mytechbytes.starterkit.teams.dto.Membership;
import com.mytechbytes.starterkit.teams.service.TeamService;
import com.mytechbytes.starterkit.users.dto.Account;
import com.mytechbytes.starterkit.users.dto.AccountStatus;
import com.mytechbytes.starterkit.users.dto.UserResponse;
import com.mytechbytes.starterkit.users.service.UserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Describes who is signed in: the account, what it may do, and its teams. */
@Service
public class SessionViews {

    private final UserService users;
    private final RoleService roles;
    private final TeamService teams;
    private final SessionService sessions;

    SessionViews(UserService users, RoleService roles, TeamService teams, SessionService sessions) {
        this.users = users;
        this.roles = roles;
        this.teams = teams;
        this.sessions = sessions;
    }

    /** Makes a team the one the session works in, and describes who is signed in as it then is. */
    @Transactional
    public Responses.Session switchTo(Principal who, UUID teamId) {
        if (teams.membershipsOf(who.userId()).stream()
                .anyMatch(m -> m.teamId().equals(teamId) && m.archivedAt() != null)) {
            throw ApiException.of(ErrorCode.CONFLICT, Message.TEAM_ARCHIVED);
        }
        sessions.setActiveTeam(who.sessionId(), teamId);
        return of(who);
    }

    @Transactional(readOnly = true)
    public Responses.Session of(Principal who) {
        var session = of(who.userId(), who.sessionId());
        if (who.viewer() == null) {
            return session;
        }
        // Someone is looking as this user: the screens say who, and until when.
        var name = users.find(who.viewer().userId()).map(Account::displayName).orElse("");
        return new Responses.Session(session.user(), session.timezone(), session.language(), session.permissions(),
                session.teams(), session.activeTeamId(), session.teamPermissions(),
                new Responses.Support(name, who.viewer().until()));
    }

    @Transactional(readOnly = true)
    public Responses.Session of(UUID userId, UUID sessionId) {
        // A sign-in does not outlive its account, or the account's right to be used.
        var account = users.find(userId).filter(found -> found.status() == AccountStatus.ACTIVE)
                .orElseThrow(ApiException::unauthorized);
        var role = roles.platformRole(userId);
        var memberships = teams.membershipsOf(userId);
        var held = roles.rolesOfMembers(memberships.stream().map(Membership::memberId).toList());
        // A team put away is not one to work in.
        List<Responses.Team> shown = memberships.stream().filter(m -> m.archivedAt() == null).map(m -> {
            var own = held.get(m.teamId());
            return new Responses.Team(m.teamId(), m.name(), m.slug(), m.personal(),
                    m.logoId() == null ? null : "/api/v1/files/" + m.logoId(), own == null ? null : own.id(),
                    own == null ? "" : own.name());
        }).toList();
        UUID active = null;
        List<String> teamPermissions = List.of();
        if (!shown.isEmpty()) {
            // The team last chosen, if the person still belongs to it; otherwise the first.
            var chosen = sessions.activeTeam(sessionId).orElse(null);
            active = shown.stream().map(Responses.Team::id).filter(id -> id.equals(chosen)).findFirst()
                    .orElse(shown.getFirst().id());
            teamPermissions = roles.teamPermissions(userId, active);
        }
        return new Responses.Session(
                UserResponse.of(account, role.map(RoleView::id).orElse(null), role.map(RoleView::name).orElse("")),
                account.timezone(), account.language(), roles.platformPermissions(userId), shown, active,
                teamPermissions, null);
    }
}
