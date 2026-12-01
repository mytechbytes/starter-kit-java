package com.mytechbytes.starterkit.teams.service;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import com.mytechbytes.starterkit.admin.service.PlatformSettings;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.notifications.dto.Event;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import com.mytechbytes.starterkit.teams.entity.Team;
import com.mytechbytes.starterkit.teams.entity.TeamMember;
import com.mytechbytes.starterkit.teams.repository.TeamInvitationRepository;
import com.mytechbytes.starterkit.teams.repository.TeamMemberRepository;
import com.mytechbytes.starterkit.teams.repository.TeamRepository;
import com.mytechbytes.starterkit.users.dto.Account;
import com.mytechbytes.starterkit.users.dto.AccountStatus;
import com.mytechbytes.starterkit.users.service.EmailAddresses;
import com.mytechbytes.starterkit.users.service.UserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What the installation's administrators may do to any team. Nothing here asks about membership or permission: the
 * address has asked the platform's. Each change holds the team, as a member's change does, and the owner is told.
 */
@Service
public class TeamAdministration {

    /** A role a member of a team may be given. */
    public record RoleChoice(UUID id, String name, boolean shared) {
    }

    private final TeamRepository teams;
    private final TeamMemberRepository members;
    private final TeamInvitationRepository invitations;
    private final TeamChanges changes;
    private final TeamService teamService;
    private final TeamManagement management;
    private final TeamMembers teamMembers;
    private final RoleService roles;
    private final UserService users;
    private final TransactionTemplate transaction;
    private final java.time.Clock clock;
    private final PlatformSettings settings;

    TeamAdministration(TeamRepository teams, TeamMemberRepository members, TeamInvitationRepository invitations,
            TeamChanges changes, TeamService teamService, TeamManagement management, TeamMembers teamMembers,
            RoleService roles, UserService users, TransactionTemplate transaction, java.time.Clock clock,
            PlatformSettings settings) {
        this.settings = settings;
        this.teams = teams;
        this.members = members;
        this.invitations = invitations;
        this.changes = changes;
        this.teamService = teamService;
        this.management = management;
        this.teamMembers = teamMembers;
        this.roles = roles;
        this.users = users;
        this.transaction = transaction;
        this.clock = clock;
    }

    private static ApiException conflict(Message message) {
        return ApiException.of(ErrorCode.CONFLICT, message);
    }

    private static ApiException problem(String field, Message message) {
        return ApiException.invalid(Map.of(field, message), message);
    }

    private static ApiException personal(Message what) {
        return ApiException.of(ErrorCode.CONFLICT, Message.PERSONAL_TEAM_STAYS, Map.of("what", what));
    }

    private void administer(UUID teamId, Consumer<Team> work) {
        transaction.executeWithoutResult(
                status -> work.accept(teams.lock(teamId).orElseThrow(ApiException::notFound)));
    }

    /** Tells a team's owner what an administrator did, unless the owner did it. name fills "{name}" in the news. */
    private void tellOwner(Team team, UUID ownerId, Message change, String name) {
        if (!TeamChanges.caller().equals(ownerId)) {
            changes.tell(ownerId, Event.TEAM_ADMINISTERED, team, "/settings/teams",
                    Map.of("Change", change.english().replace("{name}", name)));
        }
    }

    /** Puts any team away, or brings it back. */
    public void setArchived(UUID teamId, boolean archived) {
        administer(teamId, team -> {
            if (team.personal()) {
                throw personal(Message.WORD_ARCHIVED);
            }
            if (archived == (team.archivedAt() != null)) {
                return;
            }
            team.archive(archived ? clock.instant() : null);
            changes.record(archived ? "team.archived" : "team.restored", teamId, "team", teamId,
                    Map.of("byAdministrator", true));
            if (archived) {
                teamService.ended(teamId);
            }
            tellOwner(team, team.ownerUserId(),
                    archived ? Message.TEAM_WAS_ARCHIVED : Message.TEAM_WAS_RESTORED, "");
        });
    }

    /** Removes any team but a personal one. */
    public void delete(UUID teamId) {
        administer(teamId, team -> {
            if (team.personal()) {
                throw personal(Message.WORD_DELETED);
            }
            tellOwner(team, team.ownerUserId(), Message.TEAM_WAS_DELETED, "");
            teamService.discard(team);
        });
    }

    /** Makes another active member the owner of a team, for one whose owner cannot do it. */
    public void transfer(UUID teamId, UUID memberId) {
        administer(teamId, team -> {
            if (team.personal()) {
                throw personal(Message.WORD_HANDED_ON);
            }
            var previous = team.ownerUserId();
            var target = (memberId == null ? java.util.Optional.<TeamMember>empty() : members.of(teamId, memberId))
                    .filter(m -> !m.userId().equals(previous) && m.status().equals(TeamMember.ACTIVE));
            var account = target.flatMap(m -> users.find(m.userId()))
                    .filter(a -> a.status() == AccountStatus.ACTIVE)
                    .orElseThrow(() -> problem("memberId", Message.OTHER_ACTIVE_MEMBER));
            management.handOver(team, previous, target.get());
            tellOwner(team, previous, Message.TEAM_WAS_HANDED, account.displayName());
        });
    }

    /**
     * Puts someone with an account into a team, without asking them or the team. The member and the owner are told.
     */
    public void addMember(UUID teamId, String email, UUID roleId) {
        var address = EmailAddresses.normalize(email)
                .orElseThrow(() -> problem("email", Message.ENTER_VALID_EMAIL));
        var caller = TeamChanges.caller();
        administer(teamId, team -> {
            if (team.personal()) {
                throw conflict(Message.PERSONAL_FOR_ONE);
            }
            if (team.archivedAt() != null) {
                throw conflict(Message.TEAM_ARCHIVED_RESTORE);
            }
            var role = (roleId == null ? java.util.Optional.<com.mytechbytes.starterkit.rbac.dto.TeamRole>empty()
                    : roles.findTeamRole(teamId, roleId))
                    .orElseThrow(() -> problem("roleId", Message.ROLE_OF_TEAM));
            if (role.locked()) {
                throw problem("roleId", Message.ROLE_WITH_OWNERSHIP);
            }
            Account account = users.findByEmail(address).filter(a -> a.status() == AccountStatus.ACTIVE)
                    .orElseThrow(() -> problem("email", Message.NO_ACTIVE_ACCOUNT));
            if (account.id().equals(caller)) {
                throw problem("email", Message.NOT_ADD_YOURSELF);
            }
            if (members.ofUser(teamId, account.id())
                    .filter(m -> !m.status().equals(TeamMember.REMOVED)).isPresent()) {
                throw problem("email", Message.ALREADY_IN_TEAM);
            }
            changes.seat(teamId, address, true);
            changes.admit(teamId, account.id(), role.id(), caller);
            invitations.pending(teamId, address.toLowerCase(java.util.Locale.ROOT))
                    .ifPresent(i -> i.answer("cancelled", clock.instant()));
            changes.record("team.member_added", teamId, "user", account.id(),
                    Map.of("roleId", role.id().toString(), "byAdministrator", true));
            changes.tell(account.id(), Event.TEAM_MEMBER_ADDED, team, "/teams/" + teamId,
                    Map.of("Role", role.name()));
            tellOwner(team, team.ownerUserId(), Message.TEAM_HAD_ADDED, account.displayName());
        });
    }

    /** Takes someone out of a team. Its owner stays until ownership is handed on. */
    public void removeMember(UUID teamId, UUID memberId) {
        var caller = TeamChanges.caller();
        administer(teamId, team -> {
            var member = members.of(teamId, memberId).orElseThrow(ApiException::notFound);
            if (member.userId().equals(team.ownerUserId())) {
                throw conflict(Message.OWNER_STAYS_UNTIL_HANDED_ON);
            }
            if (member.userId().equals(caller)) {
                throw conflict(Message.OWN_MEMBERSHIP);
            }
            if (member.status().equals(TeamMember.REMOVED)) {
                throw conflict(Message.NO_LONGER_IN_TEAM);
            }
            var account = users.find(member.userId()).orElseThrow(ApiException::notFound);
            teamMembers.end(teamId, member, TeamMember.REMOVED);
            changes.record("team.member_removed", teamId, "user", member.userId(), Map.of("byAdministrator", true));
            changes.tell(member.userId(), Event.TEAM_MEMBER_REMOVED, team, "/settings/teams", Map.of());
            tellOwner(team, team.ownerUserId(), Message.TEAM_HAD_REMOVED, account.displayName());
        });
    }

    /**
     * Brings a deleted team back. Deleting kept the team, its members and their roles; what it ended stays ended: its
     * invitations and its logo.
     */
    public void restore(UUID teamId) {
        var caller = TeamChanges.caller();
        transaction.executeWithoutResult(status -> {
            // One that was a person's own goes with their account, which is given a new one when it comes back.
            var team = teams.lockDeleted(teamId).orElseThrow(ApiException::notFound);
            var owner = users.find(team.ownerUserId())
                    .orElseThrow(() -> conflict(Message.OWNER_ACCOUNT_DELETED));
            var slug = team.slug();
            // Another team may have taken its address meanwhile.
            if (teams.slugTaken(slug)) {
                var suffix = new byte[4];
                new java.security.SecureRandom().nextBytes(suffix);
                slug = TeamService.slugify(slug.substring(0, Math.min(slug.length(), 60))) + "-"
                        + java.util.HexFormat.of().formatHex(suffix);
            }
            team.restore(slug);
            teams.flush();
            // An account that was deleted was taken out of its teams: the owner is put back.
            var membership = members.ofUser(teamId, owner.id());
            if (membership.isEmpty() || membership.get().status().equals(TeamMember.REMOVED)) {
                changes.admit(teamId, owner.id(), settings.teamOwnerRole(), null);
            } else {
                membership.get().standing(TeamMember.ACTIVE, clock.instant());
                roles.assignTeamRole(teamId, membership.get().id(), settings.teamOwnerRole(), null);
            }
            members.flush();
            // A role deleted while the team was gone took itself from members here too: they get the usual one.
            var usual = changes.defaultRole(team);
            teams.withoutRole(teamId).forEach(member -> roles.assignTeamRole(teamId, member, usual, null));
            changes.record("team.recovered", teamId, "team", teamId, Map.of("name", team.name()));
            if (!caller.equals(owner.id())) {
                changes.tell(owner.id(), Event.TEAM_ADMINISTERED, team, "/teams/" + teamId,
                        Map.of("Change", Message.TEAM_WAS_RECOVERED.english()));
            }
        });
    }

    /** The roles a member of a team may be given: not the owner's, which only ownership gives. */
    public List<RoleChoice> roles(UUID teamId) {
        return roles.teamRoles(teamId).stream().filter(role -> !role.locked())
                .map(role -> new RoleChoice(role.id(), role.name(), role.shared())).toList();
    }
}
