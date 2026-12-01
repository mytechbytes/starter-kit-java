package com.mytechbytes.starterkit.teams.service;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.admin.service.PlatformSettings;
import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.files.service.FileService;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import com.mytechbytes.starterkit.teams.dto.Membership;
import com.mytechbytes.starterkit.teams.entity.Team;
import com.mytechbytes.starterkit.teams.entity.TeamMember;
import com.mytechbytes.starterkit.teams.repository.TeamInvitationRepository;
import com.mytechbytes.starterkit.teams.repository.TeamMemberRepository;
import com.mytechbytes.starterkit.teams.repository.TeamRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What other modules need of teams: making one, one's memberships, and leaving them all. */
@Service
@Transactional
public class TeamService {

    private final TeamRepository teams;
    private final TeamMemberRepository members;
    private final RoleService roles;
    private final PlatformSettings settings;
    private final AuditRecorder audit;
    private final FileService files;
    private final TeamInvitationRepository invitations;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    // Asked for when first needed: whoever is told may itself ask about teams.
    private final ObjectProvider<TeamEnding> endings;

    TeamService(TeamRepository teams, TeamMemberRepository members, RoleService roles, PlatformSettings settings,
            AuditRecorder audit, FileService files, TeamInvitationRepository invitations, Clock clock,
            ObjectProvider<TeamEnding> endings) {
        this.endings = endings;
        this.files = files;
        this.invitations = invitations;
        this.teams = teams;
        this.members = members;
        this.roles = roles;
        this.settings = settings;
        this.audit = audit;
        this.clock = clock;
    }

    /** The part of a team's address made from its name. */
    static String slugify(String name) {
        var slug = new StringBuilder();
        var gap = false;
        for (var c : name.toLowerCase(java.util.Locale.ROOT).toCharArray()) {
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
                if (gap && !slug.isEmpty()) {
                    slug.append('-');
                }
                gap = false;
                slug.append(c);
                if (slug.length() >= 60) {
                    break;
                }
            } else {
                gap = true;
            }
        }
        return slug.isEmpty() ? "team" : slug.toString(); // a name in another alphabet
    }

    /**
     * Makes a team with its owner as the first member, holding the owner role. All of it happens or none. It checks no
     * permission: callers decide who may.
     */
    public UUID create(String name, UUID ownerId, boolean personal) {
        return create(name, null, ownerId, personal);
    }

    /**
     * A name goes into subjects and sentences, where a line break could pass off what follows as the application's, so
     * it is kept to one line.
     */
    static String oneLine(String name) {
        return name.replaceAll("[\\p{Cc}\\u2028\\u2029]", " ").strip();
    }

    public UUID create(String name, String description, UUID ownerId, boolean personal) {
        var line = oneLine(name);
        if (line.isEmpty() || line.codePointCount(0, line.length()) > 80) {
            throw new IllegalArgumentException("a team needs a name of at most 80 characters");
        }
        var slug = slugify(line);
        if (teams.slugTaken(slug)) {
            var suffix = new byte[4];
            random.nextBytes(suffix);
            slug += "-" + HexFormat.of().formatHex(suffix);
        }
        var team = teams.saveAndFlush(new Team(Ids.next(), line, slug, description, ownerId, personal));
        var member = members.saveAndFlush(new TeamMember(Ids.next(), team.id(), ownerId, clock.instant(), null));
        roles.assignTeamRole(team.id(), member.id(), settings.teamOwnerRole(), null);
        audit.record(new AuditEntry(AuditEntry.Category.TEAM, "team.created", "team", team.id(), team.id(), Map.of()));
        return team.id();
    }

    /** Gives a person a team of their own, named after them. */
    public UUID createPersonal(String ownerName, UUID ownerId) {
        var name = ownerName.codePointCount(0, ownerName.length()) <= 73 ? ownerName
                : ownerName.substring(0, ownerName.offsetByCodePoints(0, 73));
        return create(name + "'s team", ownerId, true);
    }

    /** Gives a person a membership and its role. It checks no permission: callers decide who may. */
    public void addMember(UUID teamId, UUID userId, UUID roleId, UUID addedBy) {
        var member = members.saveAndFlush(new TeamMember(Ids.next(), teamId, userId, clock.instant(), addedBy));
        roles.assignTeamRole(teamId, member.id(), roleId, addedBy);
        audit.record(new AuditEntry(AuditEntry.Category.TEAM, "team.member_added", "user", userId, teamId,
                Map.of("roleId", roleId.toString())));
    }

    /** Whether two people are active members of one team. */
    @Transactional(readOnly = true)
    public boolean shareTeam(UUID first, UUID second) {
        return teams.share(first, second);
    }

    /**
     * The names of the teams a person owns which others belong to. The teams are held until the transaction ends, so
     * that nobody joins one while its owner leaves.
     */
    public List<String> ownedWithOthers(UUID userId) {
        return teams.lockOwnedBy(userId).stream().filter(team -> teams.hasOtherMembers(team.id(), userId))
                .map(Team::name).toList();
    }

    /**
     * Takes a person who is being deleted out of every team, deletes the teams that are theirs alone and forgets their
     * invitations. {@link #ownedWithOthers} must have found none, and the account must not yet be erased.
     */
    public void leaveAll(UUID userId) {
        teams.lockOwnedBy(userId).forEach(this::discard);
        teams.cancelInvitations(new UUID(0, 0), userId);
        teams.deleteInvitationsTo(userId);
        teams.removeMemberships(userId, clock.instant());
    }

    /** Deletes a team that is held: its invitations end and its logo goes. */
    void discard(Team team) {
        var logo = team.logoFileId();
        teams.cancelInvitations(team.id(), new UUID(0, 0));
        team.delete(clock.instant());
        teams.flush();
        if (logo != null) {
            files.delete(logo);
        }
        audit.record(new AuditEntry(AuditEntry.Category.TEAM, "team.deleted", "team", team.id(), team.id(),
                Map.of("name", team.name())));
        ended(team.id());
    }

    /** Says that a team has been archived or deleted, in the same change. */
    void ended(UUID teamId) {
        endings.orderedStream().forEach(listener -> listener.ended(teamId));
    }

    /** Withdraws what someone who stops being active in a team had sent. */
    void cancelInvitationsBy(UUID teamId, UUID userId) {
        invitations.sentBy(teamId, userId).forEach(i -> i.answer("cancelled", clock.instant()));
    }

    @Transactional(readOnly = true)
    public Map<UUID, Instant> joinedAt(UUID userId) {
        return teams.joined(userId).stream()
                .collect(java.util.stream.Collectors.toMap(row -> (UUID) row[0], row -> (Instant) row[1]));
    }

    @Transactional(readOnly = true)
    public boolean hasMembership(UUID teamId, UUID userId) {
        return teams.anyMembership(teamId, userId);
    }

    @Transactional(readOnly = true)
    public Optional<UUID> findByOwnerAndName(UUID ownerId, String name) {
        return teams.ownedCalled(ownerId, name).stream().findFirst();
    }

    @Transactional(readOnly = true)
    public List<Membership> membershipsOf(UUID userId) {
        return teams.membershipsOf(userId).stream().map(row -> new Membership((UUID) row[0], (UUID) row[1],
                (String) row[2], (String) row[3], (Boolean) row[4], (UUID) row[5], (Instant) row[6])).toList();
    }
}
