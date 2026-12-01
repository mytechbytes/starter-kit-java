package com.mytechbytes.starterkit.teams.service;

import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.admin.service.PlatformSettings;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.list.ListPage;
import com.mytechbytes.starterkit.common.list.ListQuery;
import com.mytechbytes.starterkit.common.list.NativePage;
import com.mytechbytes.starterkit.common.ratelimit.RateLimit;
import com.mytechbytes.starterkit.common.ratelimit.RateLimiter;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.common.text.Text;
import com.mytechbytes.starterkit.features.service.FeatureFlags;
import com.mytechbytes.starterkit.files.service.FileService;
import com.mytechbytes.starterkit.files.service.Pictures;
import com.mytechbytes.starterkit.notifications.dto.Event;
import com.mytechbytes.starterkit.rbac.service.Authorizer;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import com.mytechbytes.starterkit.teams.dto.TeamDetail;
import com.mytechbytes.starterkit.teams.dto.TeamResponse;
import com.mytechbytes.starterkit.teams.entity.Team;
import com.mytechbytes.starterkit.teams.entity.TeamMember;
import com.mytechbytes.starterkit.teams.repository.TeamLists;
import com.mytechbytes.starterkit.teams.repository.TeamMemberRepository;
import com.mytechbytes.starterkit.teams.repository.TeamRepository;
import com.mytechbytes.starterkit.users.dto.AccountStatus;
import com.mytechbytes.starterkit.users.service.UserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Teams themselves: listing, making, changing, putting away, handing on and deleting. */
@Service
public class TeamManagement {

    private static final String UPDATE = "team:teams.team.update";
    private static final String DELETE = "team:teams.team.delete";
    private static final String OWNERSHIP = "team:teams.ownership.update";
    private static final int LOGO_SIZE = 256;
    private static final int MAX_DESCRIPTION = 500;
    private static final RateLimit CREATE = new RateLimit("team_create", 20, Duration.ofHours(1));

    /** A team's form as sent: the whole of it. No default role, or 0 days, leaves the installation's choice. */
    public record Changes(String name, String description, UUID defaultRoleId, int invitationDays) {
    }

    private final TeamRepository teams;
    private final TeamMemberRepository members;
    private final TeamLists lists;
    private final TeamService teamService;
    private final TeamChanges changes;
    private final Authorizer authorizer;
    private final RoleService roles;
    private final PlatformSettings settings;
    private final UserService users;
    private final FeatureFlags features;
    private final RateLimiter limiter;
    private final FileService files;
    private final Pictures pictures;
    private final Clock clock;

    private final PlanLimits plans;

    TeamManagement(TeamRepository teams, TeamMemberRepository members, TeamLists lists, TeamService teamService,
            TeamChanges changes, Authorizer authorizer, RoleService roles, PlatformSettings settings,
            UserService users, FeatureFlags features, RateLimiter limiter, FileService files, Pictures pictures,
            Clock clock, PlanLimits plans) {
        this.plans = plans;
        this.teams = teams;
        this.members = members;
        this.lists = lists;
        this.teamService = teamService;
        this.changes = changes;
        this.authorizer = authorizer;
        this.roles = roles;
        this.settings = settings;
        this.users = users;
        this.features = features;
        this.limiter = limiter;
        this.files = files;
        this.pictures = pictures;
        this.clock = clock;
    }

    private static String address(Object fileId) {
        return fileId == null ? null : "/api/v1/files/" + fileId;
    }

    private static TeamResponse response(Object[] row, UUID caller) {
        return new TeamResponse((UUID) row[0], (String) row[1], (String) row[2], (String) row[3], address(row[6]),
                (Boolean) row[5], caller.equals(row[4]), (String) row[13], (UUID) row[11], (String) row[12],
                ((Number) row[14]).longValue(), NativePage.moment(row[7]), NativePage.moment(row[10]),
                NativePage.moment(row[8]));
    }

    /** The caller's teams. status is "", "active" or "archived". */
    @Transactional(readOnly = true)
    public ListPage<TeamResponse> mine(String search, String status, ListQuery query) {
        var caller = TeamChanges.caller();
        var found = lists.summaries(caller, null, search, status, query.sort(), query.descending(), query.pageSize(),
                (query.page() - 1) * query.pageSize());
        return ListPage.of(found.rows().stream().map(row -> response(row, caller)).toList(), found.total(), query);
    }

    /** A team the caller belongs to. */
    @Transactional(readOnly = true)
    public TeamDetail view(UUID teamId) {
        var caller = TeamChanges.caller();
        var found = lists.summaries(caller, teamId, "", "", "name", false, 1, 0);
        var team = teams.findById(teamId).orElseThrow(ApiException::notFound);
        if (found.rows().isEmpty()) {
            throw ApiException.notFound();
        }
        var row = found.rows().getFirst();
        return TeamDetail.of(response(row, caller), (UUID) row[9], roles.teamPermissions(caller, teamId),
                changes.defaultRole(team), TeamChanges.invitationDays(team));
    }

    /** A team's name and description, trimmed, and what is wrong with them. */
    private record Details(String name, String description, Map<String, Text> problems) {
    }

    private static Details details(String name, String description) {
        var problems = new LinkedHashMap<String, Text>();
        var line = TeamService.oneLine(name == null ? "" : name);
        var about = description == null ? "" : description.strip();
        var length = line.codePointCount(0, line.length());
        if (length == 0 || length > 80) {
            problems.put("name", Text.of(Message.TEAM_NAME));
        }
        if (about.codePointCount(0, about.length()) > MAX_DESCRIPTION) {
            problems.put("description", Text.of(Message.AT_MOST, Map.of("most", MAX_DESCRIPTION)));
        }
        return new Details(line, about.isEmpty() ? null : about, problems);
    }

    /** Makes a team belonging to the caller. The address has asked whether they may. */
    public UUID createOwn(String name, String description) {
        var caller = TeamChanges.caller();
        features.require(FeatureFlags.TEAM_CREATION);
        var given = details(name, description);
        if (!given.problems().isEmpty()) {
            throw ApiException.invalidInputs(given.problems());
        }
        limiter.hit(CREATE, caller.toString());
        return teamService.create(given.name(), given.description(), caller, false);
    }

    /** Changes a team's name, description and settings. Its address stays as it was. */
    public void update(UUID teamId, Changes input) {
        var given = details(input.name(), input.description());
        if (input.invitationDays() != 0
                && (input.invitationDays() < 1 || input.invitationDays() > TeamChanges.MAX_INVITATION_DAYS)) {
            given.problems().put("invitationDays", Text.of(Message.INVITATION_DAYS));
        }
        if (!given.problems().isEmpty()) {
            throw ApiException.invalidInputs(given.problems());
        }
        changes.change(teamId, UPDATE, acting -> {
            var team = acting.team();
            var chosen = team.defaultRoleId();
            if (input.defaultRoleId() == null) {
                chosen = null;
            } else if (!input.defaultRoleId().equals(changes.defaultRole(team))) {
                // Keeping what is there asks nothing of the caller; choosing another is giving it to whoever comes.
                try {
                    changes.assignable(acting, input.defaultRoleId());
                } catch (ApiException refusal) {
                    throw ApiException.invalidInputs(Map.of("defaultRoleId", refusal.text()));
                }
                chosen = input.defaultRoleId();
            }
            team.change(given.name(), given.description(), chosen, input.invitationDays());
            changes.record("team.updated", teamId, "team", teamId, Map.of("name", given.name()));
            return null;
        });
    }

    private static ApiException personal(Message what) {
        return ApiException.of(ErrorCode.CONFLICT, Message.PERSONAL_TEAM_STAYS, Map.of("what", what));
    }

    /** Puts a team away, or brings it back. */
    public void setArchived(UUID teamId, boolean archived) {
        changes.change(teamId, DELETE, acting -> {
            if (acting.team().personal()) {
                throw personal(Message.WORD_ARCHIVED);
            }
            if (archived != (acting.team().archivedAt() != null)) {
                acting.team().archive(archived ? clock.instant() : null);
                changes.record(archived ? "team.archived" : "team.restored", teamId, "team", teamId, Map.of());
                if (archived) {
                    teamService.ended(teamId);
                }
            }
            return null;
        });
    }

    /** Removes a team for good, as far as anyone can see. The caller has been asked to confirm it is them. */
    public void delete(UUID teamId) {
        changes.change(teamId, DELETE, acting -> {
            if (acting.team().personal()) {
                throw personal(Message.WORD_DELETED);
            }
            teamService.discard(acting.team());
            return null;
        });
    }

    /**
     * Makes another member the owner. Only the owner may, whatever anyone else's role allows. The caller has been asked
     * to confirm it is them.
     */
    public void transfer(UUID teamId, UUID memberId) {
        changes.change(teamId, OWNERSHIP, acting -> {
            var team = acting.team();
            if (!team.ownerUserId().equals(acting.userId())) {
                throw ApiException.of(ErrorCode.FORBIDDEN, Message.OWNER_HANDS_ON);
            }
            if (team.personal()) {
                throw personal(Message.WORD_HANDED_ON);
            }
            var target = members.of(teamId, memberId).orElseThrow(ApiException::notFound);
            var usable = !target.userId().equals(acting.userId()) && target.status().equals(TeamMember.ACTIVE)
                    && users.find(target.userId()).filter(a -> a.status() == AccountStatus.ACTIVE).isPresent();
            if (!usable) {
                throw ApiException.invalid(Map.of("memberId", Message.OTHER_ACTIVE_MEMBER),
                        Message.OTHER_ACTIVE_MEMBER);
            }
            handOver(team, acting.userId(), target);
            return null;
        });
    }

    /** Makes the target member the owner of a held team; the former owner gets the installation's role for one. */
    void handOver(Team team, UUID formerId, TeamMember target) {
        var former = members.ofUser(team.id(), formerId).orElseThrow(ApiException::notFound);
        team.owner(target.userId());
        teams.flush();
        roles.assignTeamRole(team.id(), target.id(), settings.teamOwnerRole(), formerId);
        roles.assignTeamRole(team.id(), former.id(), settings.formerOwnerRole(), formerId);
        changes.record("team.ownership_transferred", team.id(), "user", target.userId(),
                Map.of("from", formerId.toString()));
        changes.tell(target.userId(), Event.TEAM_OWNERSHIP, team, "/teams/" + team.id(), Map.of());
    }

    /** Replaces a team's logo with the middle of the uploaded picture. */
    public void setLogo(UUID teamId, byte[] upload) {
        byte[] picture;
        try {
            picture = pictures.square(upload, LOGO_SIZE);
        } catch (Pictures.Refused e) {
            var problem = e.tooLarge() ? Message.PICTURE_PIXELS : Message.PICTURE_KIND;
            throw ApiException.invalid(Map.of("picture", problem), problem);
        }
        changes.change(teamId, UPDATE, acting -> {
            // The logo replaced no longer takes its room.
            plans.storageRoom(teamId, files.teamBytes(teamId, acting.team().logoFileId()) + picture.length);
            var saved = files.saveForTeam(teamId, FileService.TEAM_LOGO, "image/jpeg", ".jpg", picture);
            swapLogo(acting.team(), saved, "team.logo_changed");
            return null;
        });
    }

    public void removeLogo(UUID teamId) {
        changes.change(teamId, UPDATE, acting -> {
            if (acting.team().logoFileId() != null) {
                swapLogo(acting.team(), null, "team.logo_removed");
            }
            return null;
        });
    }

    private void swapLogo(Team team, UUID next, String action) {
        var old = team.logoFileId();
        team.logo(next);
        teams.flush(); // the old file is no longer pointed at before it goes
        if (old != null) {
            files.delete(old);
        }
        changes.record(action, team.id(), "team", team.id(), Map.of());
    }
}
