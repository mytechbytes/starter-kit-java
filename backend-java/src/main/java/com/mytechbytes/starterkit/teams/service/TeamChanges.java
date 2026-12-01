package com.mytechbytes.starterkit.teams.service;

import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import com.mytechbytes.starterkit.admin.service.PlatformSettings;
import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.notifications.dto.Event;
import com.mytechbytes.starterkit.notifications.service.Notifier;
import com.mytechbytes.starterkit.rbac.dto.TeamRole;
import com.mytechbytes.starterkit.rbac.service.Authorizer;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import com.mytechbytes.starterkit.teams.entity.Team;
import com.mytechbytes.starterkit.teams.entity.TeamMember;
import com.mytechbytes.starterkit.teams.repository.TeamMemberRepository;
import com.mytechbytes.starterkit.teams.repository.TeamRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** What every change to a team shares: how it begins, which roles may be given, and who is told. */
@Component
class TeamChanges {

    static final int DEFAULT_INVITATION_DAYS = 7;
    static final int MAX_INVITATION_DAYS = 30;

    /** A signed-in person changing a team, as things stand inside the transaction. */
    record Acting(UUID userId, Team team, Set<String> held) {
    }

    private final TeamRepository teams;
    private final TeamMemberRepository members;
    private final RoleService roles;
    private final Authorizer authorizer;
    private final PlatformSettings settings;
    private final PlanLimits plans;
    private final Notifier notifier;
    private final AuditRecorder audit;
    private final TransactionTemplate transaction;
    private final Clock clock;

    TeamChanges(TeamRepository teams, TeamMemberRepository members, RoleService roles, Authorizer authorizer,
            PlatformSettings settings, PlanLimits plans, Notifier notifier, AuditRecorder audit,
            TransactionTemplate transaction, Clock clock) {
        this.teams = teams;
        this.members = members;
        this.roles = roles;
        this.authorizer = authorizer;
        this.settings = settings;
        this.plans = plans;
        this.notifier = notifier;
        this.audit = audit;
        this.transaction = transaction;
        this.clock = clock;
    }

    static UUID caller() {
        return Principal.current().orElseThrow(ApiException::unauthorized).userId();
    }

    /**
     * How every change to a team begins. The team is held, so that changes to it happen one after another, and the
     * caller's right is asked for again: what the address allowed a moment ago may have been taken away.
     */
    <T> T change(UUID teamId, String needs, Function<Acting, T> work) {
        var userId = caller();
        return transaction.execute(status -> {
            var team = teams.lock(teamId).orElseThrow(ApiException::notFound);
            authorizer.requireInTeam(userId, teamId, needs);
            return work.apply(new Acting(userId, team, Set.copyOf(roles.teamPermissions(userId, teamId))));
        });
    }

    private static ApiException roleProblem(Message message) {
        return ApiException.invalid(Map.of("roleId", message), message);
    }

    /** A role the caller may give: one of the team's, not the owner's, and no more than they hold. */
    TeamRole assignable(Acting acting, UUID roleId) {
        var role = roles.findTeamRole(acting.team().id(), roleId)
                .orElseThrow(() -> roleProblem(Message.ROLE_OF_TEAM));
        if (role.locked()) {
            throw roleProblem(Message.ROLE_WITH_OWNERSHIP);
        }
        if (!acting.held().containsAll(role.permissions())) {
            throw roleProblem(Message.ROLE_BEYOND_YOURS);
        }
        return role;
    }

    /** The role offered to a new member: the team's choice if it still stands, otherwise the installation's. */
    UUID defaultRole(Team team) {
        var chosen = team.defaultRoleId();
        return chosen != null && roles.findTeamRole(team.id(), chosen).isPresent() ? chosen
                : settings.defaultTeamRole();
    }

    static int invitationDays(Team team) {
        return team.invitationDays() > 0 ? team.invitationDays() : DEFAULT_INVITATION_DAYS;
    }

    /**
     * Refuses one more member to a team whose plan has no room. An open invitation holds a seat, so that those invited
     * can join; {@code except} is an address whose invitation this takes the place of. The team must be held.
     */
    void seat(UUID teamId, String except, boolean countInvited) {
        var seats = members.seats(teamId);
        if (countInvited) {
            seats += members.invited(teamId, except, clock.instant());
        }
        plans.room(teamId, "members", seats);
    }

    /** Makes someone who is not in the team an active member holding the role: a new membership, or the old one again. */
    UUID admit(UUID teamId, UUID userId, UUID roleId, UUID by) {
        var existing = members.ofUser(teamId, userId);
        TeamMember member;
        if (existing.isEmpty()) {
            member = members.saveAndFlush(new TeamMember(Ids.next(), teamId, userId, clock.instant(), by));
        } else {
            member = existing.get();
            if (!member.status().equals(TeamMember.REMOVED)) {
                throw ApiException.of(com.mytechbytes.starterkit.common.error.ErrorCode.CONFLICT, Message.ALREADY_IN_TEAM);
            }
            member.rejoin(clock.instant(), by);
        }
        roles.assignTeamRole(teamId, member.id(), roleId, by);
        return member.id();
    }

    void record(String action, UUID teamId, String targetType, UUID targetId, Map<String, Object> metadata) {
        audit.record(new AuditEntry(AuditEntry.Category.TEAM, action, targetType, targetId, teamId, metadata));
    }

    /** Gives someone news about a team. */
    void tell(UUID userId, Event event, Team team, String path, Map<String, String> data) {
        var all = new HashMap<>(data);
        all.put("Team", team.name());
        notifier.notify(event, userId, all, path, team.id());
    }
}
