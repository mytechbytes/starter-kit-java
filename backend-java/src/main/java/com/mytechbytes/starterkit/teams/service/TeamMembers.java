package com.mytechbytes.starterkit.teams.service;

import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.mytechbytes.starterkit.admin.service.PlatformSettings;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.list.ListPage;
import com.mytechbytes.starterkit.common.list.NativePage;
import com.mytechbytes.starterkit.common.ratelimit.RateLimit;
import com.mytechbytes.starterkit.common.ratelimit.RateLimiter;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.notifications.dto.Event;
import com.mytechbytes.starterkit.rbac.dto.TeamRole;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import com.mytechbytes.starterkit.teams.dto.PeopleQuery;
import com.mytechbytes.starterkit.teams.dto.PersonResponse;
import com.mytechbytes.starterkit.teams.entity.TeamMember;
import com.mytechbytes.starterkit.teams.repository.TeamInvitationRepository;
import com.mytechbytes.starterkit.teams.repository.TeamLists;
import com.mytechbytes.starterkit.teams.repository.TeamMemberRepository;
import com.mytechbytes.starterkit.teams.repository.TeamRepository;
import com.mytechbytes.starterkit.users.dto.Account;
import com.mytechbytes.starterkit.users.dto.AccountStatus;
import com.mytechbytes.starterkit.users.service.EmailAddresses;
import com.mytechbytes.starterkit.users.service.UserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** A team's members. */
@Service
public class TeamMembers {

    private static final String ADD = "team:members.member.create";
    private static final String UPDATE = "team:members.member.update";
    private static final String REMOVE = "team:members.member.remove";
    private static final String READ_TEAM = "team:teams.team.read";
    private static final RateLimit ADDING = new RateLimit("team_add", 60, Duration.ofHours(1));

    private final TeamRepository teams;
    private final TeamMemberRepository members;
    private final TeamInvitationRepository invitations;
    private final TeamLists lists;
    private final TeamChanges changes;
    private final TeamService teamService;
    private final RoleService roles;
    private final UserService users;
    private final PlatformSettings settings;
    private final RateLimiter limiter;
    private final Clock clock;

    TeamMembers(TeamRepository teams, TeamMemberRepository members, TeamInvitationRepository invitations,
            TeamLists lists, TeamChanges changes, TeamService teamService, RoleService roles, UserService users,
            PlatformSettings settings, RateLimiter limiter, Clock clock) {
        this.teams = teams;
        this.members = members;
        this.invitations = invitations;
        this.lists = lists;
        this.changes = changes;
        this.teamService = teamService;
        this.roles = roles;
        this.users = users;
        this.settings = settings;
        this.limiter = limiter;
        this.clock = clock;
    }

    private NativePage.Rows rows(UUID teamId, UUID memberId, PeopleQuery query) {
        var page = query.page();
        return lists.people(teamId, memberId, query.search(), query.status(), query.roleId(), page.sort(),
                page.descending(), page.pageSize(), (page.page() - 1) * page.pageSize());
    }

    /** Says which of the memberships the caller may change, on the rules {@link #manageable} enforces. */
    private List<PersonResponse> people(UUID teamId, List<Object[]> rows) {
        var caller = TeamChanges.caller();
        var held = Set.copyOf(roles.teamPermissions(caller, teamId));
        var covered = new HashMap<UUID, Boolean>();
        var known = roles.teamRoles(teamId);
        known.forEach(role -> covered.put(role.id(), held.containsAll(role.permissions())));
        return rows.stream().map(row -> {
            var invitation = (Boolean) row[1];
            var userId = (UUID) row[2];
            var roleId = (UUID) row[7];
            var owner = (Boolean) row[9];
            var you = userId != null && userId.equals(caller);
            var manageable = !invitation && !owner && !TeamMember.REMOVED.equals(row[6]) && !you
                    && (roleId == null || covered.getOrDefault(roleId, true));
            return new PersonResponse((UUID) row[0], invitation ? "invitation" : "member", userId, (String) row[3],
                    (String) row[4], row[5] == null ? null : "/api/v1/files/" + row[5], (String) row[6], roleId,
                    (String) row[8], owner, you, manageable, NativePage.moment(row[10]), NativePage.moment(row[11]),
                    NativePage.moment(row[12]), NativePage.moment(row[13]), (String) row[14],
                    NativePage.moment(row[15]));
        }).toList();
    }

    /** A team's members and open invitations. The address has asked whether the caller may. */
    @Transactional(readOnly = true)
    public ListPage<PersonResponse> list(UUID teamId, PeopleQuery query) {
        var found = rows(teamId, null, query);
        return ListPage.of(people(teamId, found.rows()), found.total(), query.page());
    }

    @Transactional(readOnly = true)
    public PersonResponse one(UUID teamId, UUID memberId) {
        var found = rows(teamId, memberId,
                new PeopleQuery("", "", null, new com.mytechbytes.starterkit.common.list.ListQuery(1, 1, "name", false)));
        if (found.rows().isEmpty()) {
            throw ApiException.notFound();
        }
        return people(teamId, found.rows()).getFirst();
    }

    private static ApiException conflict(Message message) {
        return ApiException.of(ErrorCode.CONFLICT, message);
    }

    private static ApiException emailProblem(Message message) {
        return ApiException.invalid(Map.of("email", message), message);
    }

    private TeamMember member(UUID teamId, UUID memberId) {
        return members.of(teamId, memberId).orElseThrow(ApiException::notFound);
    }

    /** A membership the caller may change: not their own, not the owner's, and not of someone who can do more. */
    private TeamMember manageable(TeamChanges.Acting acting, UUID memberId) {
        var member = member(acting.team().id(), memberId);
        if (member.userId().equals(acting.userId())) {
            throw ApiException.of(ErrorCode.FORBIDDEN, Message.OWN_MEMBERSHIP);
        }
        if (member.userId().equals(acting.team().ownerUserId())) {
            throw ApiException.of(ErrorCode.FORBIDDEN, Message.OWNERS_PLACE);
        }
        if (member.status().equals(TeamMember.REMOVED)) {
            throw conflict(Message.NO_LONGER_IN_TEAM);
        }
        var held = roles.memberRole(member.id()).flatMap(id -> roles.findTeamRole(acting.team().id(), id));
        if (held.map(TeamRole::permissions).filter(p -> !acting.held().containsAll(p)).isPresent()) {
            throw ApiException.of(ErrorCode.FORBIDDEN, Message.MEMBER_BEYOND_YOU);
        }
        return member;
    }

    /** Whether someone may see that the other has an account: they share a team, or they see all users. */
    private boolean knows(UUID userId, UUID other) {
        return teams.share(userId, other)
                || roles.platformPermissions(userId).contains("platform:users.user.read");
    }

    /**
     * Adds someone who has an account, without asking them first. By default only someone the caller already shares a
     * team with: anyone else is invited, so that nobody is put into a stranger's team, and so that this cannot be used
     * to find out who has an account. The answer is the same whether or not the address has one.
     */
    public UUID addExisting(UUID teamId, String email, UUID roleId) {
        var caller = TeamChanges.caller();
        var address = EmailAddresses.normalize(email).orElseThrow(() -> emailProblem(Message.ENTER_VALID_EMAIL))
                .toLowerCase(Locale.ROOT);
        limiter.hit(ADDING, caller.toString());
        return changes.change(teamId, ADD, acting -> {
            if (acting.team().personal()) {
                throw conflict(Message.PERSONAL_FOR_ONE);
            }
            var role = changes.assignable(acting, roleId);
            var anyone = settings.addsAnyone();
            var refusal = emailProblem(anyone ? Message.NOBODY_TO_ADD : Message.SHARE_A_TEAM_FIRST);
            Account account = users.findByEmail(address).orElseThrow(() -> refusal);
            if (members.ofUser(teamId, account.id())
                    .filter(m -> !m.status().equals(TeamMember.REMOVED)).isPresent()) {
                throw conflict(Message.ALREADY_IN_TEAM);
            }
            var eligible = account.status() == AccountStatus.ACTIVE && account.emailVerifiedAt() != null
                    && (anyone || knows(acting.userId(), account.id()));
            if (!eligible) {
                throw refusal;
            }
            changes.seat(teamId, address, true);
            var memberId = changes.admit(teamId, account.id(), role.id(), acting.userId());
            invitations.pending(teamId, address).ifPresent(i -> i.answer("cancelled", clock.instant()));
            changes.record("team.member_added", teamId, "user", account.id(),
                    Map.of("roleId", role.id().toString()));
            changes.tell(account.id(), Event.TEAM_MEMBER_ADDED, acting.team(), "/teams/" + teamId,
                    Map.of("Role", role.name()));
            return memberId;
        });
    }

    public void changeRole(UUID teamId, UUID memberId, UUID roleId) {
        changes.change(teamId, UPDATE, acting -> {
            var member = manageable(acting, memberId);
            var role = changes.assignable(acting, roleId);
            var before = roles.memberRole(memberId);
            if (before.filter(role.id()::equals).isPresent()) {
                return null;
            }
            roles.assignTeamRole(teamId, memberId, role.id(), acting.userId());
            var change = new HashMap<String, Object>();
            before.ifPresent(id -> change.put("from", id.toString()));
            change.put("to", role.id().toString());
            changes.record("team.member_role_changed", teamId, "user", member.userId(), change);
            changes.tell(member.userId(), Event.TEAM_ROLE_CHANGED, acting.team(), "/teams/" + teamId,
                    Map.of("Role", role.name()));
            return null;
        });
    }

    /** Sets a membership's standing. Whoever stops being active no longer has invitations out. */
    void end(UUID teamId, TeamMember member, String status) {
        member.standing(status, clock.instant());
        if (!status.equals(TeamMember.ACTIVE)) {
            teamService.cancelInvitationsBy(teamId, member.userId());
        }
    }

    /** Stops a member using the team for a while, or lets them again. */
    public void setSuspended(UUID teamId, UUID memberId, boolean suspended) {
        changes.change(teamId, UPDATE, acting -> {
            var member = manageable(acting, memberId);
            var status = suspended ? TeamMember.SUSPENDED : TeamMember.ACTIVE;
            if (member.status().equals(status)) {
                return null;
            }
            end(teamId, member, status);
            changes.record(suspended ? "team.member_suspended" : "team.member_reactivated", teamId, "user",
                    member.userId(), Map.of());
            // The team itself is closed to someone suspended.
            changes.tell(member.userId(), suspended ? Event.TEAM_MEMBER_SUSPENDED : Event.TEAM_MEMBER_REACTIVATED,
                    acting.team(), suspended ? "/settings/teams" : "/teams/" + teamId, Map.of());
            return null;
        });
    }

    public void remove(UUID teamId, UUID memberId) {
        changes.change(teamId, REMOVE, acting -> {
            var member = manageable(acting, memberId);
            end(teamId, member, TeamMember.REMOVED);
            changes.record("team.member_removed", teamId, "user", member.userId(), Map.of());
            changes.tell(member.userId(), Event.TEAM_MEMBER_REMOVED, acting.team(), "/settings/teams", Map.of());
            return null;
        });
    }

    /** Takes the caller out of a team. Its owner hands it on first. */
    public void leave(UUID teamId) {
        changes.change(teamId, READ_TEAM, acting -> {
            if (acting.team().personal()) {
                throw ApiException.of(ErrorCode.CONFLICT, Message.PERSONAL_TEAM_STAYS,
                        Map.of("what", Message.WORD_LEFT));
            }
            if (acting.team().ownerUserId().equals(acting.userId())) {
                throw conflict(Message.YOU_OWN_THIS_TEAM);
            }
            var member = members.ofUser(teamId, acting.userId()).orElseThrow(ApiException::notFound);
            end(teamId, member, TeamMember.REMOVED);
            changes.record("team.member_left", teamId, "user", acting.userId(), Map.of());
            return null;
        });
    }
}
