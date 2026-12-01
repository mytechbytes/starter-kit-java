package com.mytechbytes.starterkit.rbac.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;

import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.common.id.Rows;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.rbac.dto.TeamRole;
import com.mytechbytes.starterkit.rbac.dto.TeamRoles;
import com.mytechbytes.starterkit.rbac.entity.Role;
import com.mytechbytes.starterkit.rbac.repository.PermissionRepository;
import com.mytechbytes.starterkit.rbac.repository.RoleRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The roles teams make. Whatever the address allowed, each change asks again, inside its transaction, what the caller
 * holds. Nobody gives, changes or takes away more than they hold.
 */
@Service
public class TeamRoleService {

    private static final String VIEW_TEAM = "team:teams.team.read";
    private static final String VIEW_MEMBERS = "team:members.member.read";
    private static final String READ = "team:authorization.role.read";
    private static final String CREATE = "team:authorization.role.create";
    private static final String UPDATE = "team:authorization.role.update";
    private static final String DELETE = "team:authorization.role.delete";
    /** Ownership passes with the team itself and is never part of a role someone makes. */
    private static final String OWNERSHIP = "team:teams.ownership.update";
    /** How many roles of its own a team may have. */
    private static final int MOST = 50;

    /** A role as someone describes it. */
    public record Input(String name, String description, List<String> permissions) {
    }

    private record Caller(Set<String> held, UUID ownRole) {
    }

    private record Change(Caller caller, List<TeamRole> roles) {
    }

    private final RoleService roles;
    private final RoleRepository stored;
    private final PermissionRepository permissions;
    private final Authorizer authorizer;
    private final TeamHolder teams;
    private final TeamRoleLimit limit;
    private final AuditRecorder audit;
    private final TransactionTemplate transaction;

    TeamRoleService(RoleService roles, RoleRepository stored, PermissionRepository permissions, Authorizer authorizer,
            TeamHolder teams, TeamRoleLimit limit, AuditRecorder audit, TransactionTemplate transaction) {
        this.roles = roles;
        this.stored = stored;
        this.permissions = permissions;
        this.authorizer = authorizer;
        this.teams = teams;
        this.limit = limit;
        this.audit = audit;
        this.transaction = transaction;
    }

    private Caller caller(UUID teamId) {
        var userId = Principal.current().orElseThrow(ApiException::unauthorized).userId();
        var held = Set.copyOf(roles.teamPermissions(userId, teamId));
        if (held.isEmpty()) {
            throw ApiException.notFound();
        }
        return new Caller(held, stored.roleOfUser(userId, teamId).orElse(null));
    }

    private static TeamRoles.Item item(TeamRole role, Caller caller) {
        var covered = caller.held().containsAll(role.permissions());
        var changeable = !role.shared() && !role.id().equals(caller.ownRole()) && covered;
        return new TeamRoles.Item(role.id(), role.name(), role.description(), role.shared(), role.locked(),
                role.permissions(), role.members(), !role.locked() && covered,
                changeable && caller.held().contains(UPDATE), changeable && caller.held().contains(DELETE));
    }

    public TeamRoles list(UUID teamId) {
        return transaction.execute(status -> {
            var caller = caller(teamId);
            var items = roles.teamRoles(teamId).stream().map(role -> item(role, caller)).toList();
            var catalogue = permissions.teamCatalogue().stream()
                    .map(p -> new TeamRoles.Permission(p.name(), p.module(), p.resource(), p.action(), p.label(),
                            !p.name().equals(OWNERSHIP) && caller.held().contains(p.name())))
                    .toList();
            return new TeamRoles(items, catalogue);
        });
    }

    public TeamRoles.Item one(UUID teamId, UUID roleId) {
        return list(teamId).items().stream().filter(role -> role.id().equals(roleId)).findFirst()
                .orElseThrow(ApiException::notFound);
    }

    /** Runs a change to the team's roles, with the team held still and the caller's right asked for afresh. */
    private <T> T change(UUID teamId, String needs, Function<Change, T> work) {
        return transaction.execute(status -> {
            teams.hold(teamId);
            var caller = caller(teamId);
            var userId = Principal.current().orElseThrow(ApiException::unauthorized).userId();
            authorizer.requireInTeam(userId, teamId, needs);
            return work.apply(new Change(caller, roles.teamRoles(teamId)));
        });
    }

    /** Adds what the chosen permissions are no use without. */
    static List<String> completed(List<String> chosen) {
        var set = new TreeSet<>(chosen);
        set.add(VIEW_TEAM);
        for (var permission : chosen) {
            if (permission.startsWith("team:members.")) {
                set.add(VIEW_MEMBERS);
                // Choosing someone's role means seeing the roles.
                if (permission.endsWith(".invite") || permission.endsWith(".create")
                        || permission.endsWith(".update")) {
                    set.add(READ);
                }
            } else if (permission.startsWith("team:authorization.role.")) {
                set.add(READ);
            }
        }
        return new ArrayList<>(set);
    }

    private static ApiException problems(Map<String, Message> found) {
        return ApiException.invalid(found);
    }

    /** Checks input against the team's roles, leaving out the one being changed, and completes it. */
    private Input check(Input input, Set<String> held, List<TeamRole> existing, UUID changing) {
        var known = permissions.teamCatalogue().stream().map(p -> p.name()).collect(
                java.util.stream.Collectors.toSet());
        var found = new LinkedHashMap<String, Message>();
        var name = input.name() == null ? "" : input.name().strip();
        var description = input.description() == null ? "" : input.description().strip();
        var chosen = input.permissions() == null ? List.<String>of() : input.permissions();
        var length = name.codePointCount(0, name.length());
        if (length == 0 || length > 40) {
            found.put("name", Message.MAX_40_NAME);
        }
        if (existing.stream().anyMatch(r -> !r.id().equals(changing) && r.name().equalsIgnoreCase(name))) {
            found.put("name", Message.ROLE_NAME_TAKEN);
        }
        if (description.codePointCount(0, description.length()) > 200) {
            found.put("description", Message.MAX_200);
        }
        for (var permission : chosen) {
            if (permission == null || !known.contains(permission)) {
                found.put("permissions", Message.NO_SUCH_PERMISSION);
            } else if (permission.equals(OWNERSHIP)) {
                found.put("permissions", Message.OWNERSHIP_ALONE);
            }
        }
        if (!found.isEmpty()) {
            throw problems(found);
        }
        var complete = completed(chosen);
        if (!held.containsAll(complete)) {
            throw problems(Map.of("permissions", Message.ONLY_YOUR_PERMISSIONS));
        }
        return new Input(name, description, complete);
    }

    private void save(Role role, List<String> granted) {
        try {
            stored.saveAndFlush(role);
        } catch (DataIntegrityViolationException e) {
            if (Rows.brokenRule(e).orElse("").equals("roles_name_key")) {
                throw problems(Map.of("name", Message.ROLE_NAME_TAKEN));
            }
            throw e;
        }
        stored.clearPermissions(role.id());
        for (var permission : granted) {
            var parts = permission.substring("team:".length()).split("\\.");
            if (stored.grant(role.id(), parts[0], parts[1], parts[2]) != 1) {
                throw new IllegalStateException("there is no permission " + permission);
            }
        }
    }

    private void record(String action, UUID teamId, UUID roleId, String name, List<String> granted) {
        audit.record(new AuditEntry(AuditEntry.Category.TEAM, action, "role", roleId, teamId,
                Map.of("name", name, "permissions", granted)));
    }

    /** Makes a role of the team's own. */
    public UUID create(UUID teamId, Input input) {
        var id = Ids.next();
        return change(teamId, CREATE, change -> {
            var own = change.roles().stream().filter(role -> !role.shared()).count();
            if (own >= MOST) {
                throw ApiException.of(ErrorCode.CONFLICT, Message.TOO_MANY_ROLES);
            }
            limit.room(teamId, own);
            var given = check(input, change.caller().held(), change.roles(), null);
            save(Role.ofTeam(id, teamId, given.name(), given.description()), given.permissions());
            record("team.role_created", teamId, id, given.name(), given.permissions());
            return id;
        });
    }

    /** The role, if the caller may change or delete it. */
    private static TeamRole changeable(Change change, UUID roleId) {
        var role = change.roles().stream().filter(r -> r.id().equals(roleId)).findFirst()
                .orElseThrow(ApiException::notFound);
        Message refusal = null;
        if (role.shared()) {
            refusal = Message.SHARED_ROLE;
        } else if (role.id().equals(change.caller().ownRole())) {
            refusal = Message.OWN_ROLE;
        } else if (!change.caller().held().containsAll(role.permissions())) {
            refusal = Message.ROLE_DOES_MORE;
        }
        if (refusal != null) {
            throw ApiException.of(ErrorCode.FORBIDDEN, refusal);
        }
        return role;
    }

    /** Changes a role of the team's own. Its holders have the new permissions at their next request. */
    public void update(UUID teamId, UUID roleId, Input input) {
        change(teamId, UPDATE, change -> {
            var role = changeable(change, roleId);
            var given = check(input, change.caller().held(), change.roles(), roleId);
            var altered = !Set.copyOf(role.permissions()).equals(Set.copyOf(given.permissions()));
            var row = stored.findById(roleId).orElseThrow(ApiException::notFound);
            row.describe(given.name(), given.description());
            save(row, given.permissions());
            record("team.role_updated", teamId, roleId, given.name(), given.permissions());
            if (altered) {
                teams.permissionsChanged(teamId, roleId, given.name());
            }
            return null;
        });
    }

    /** Removes a role of the team's own that nobody has. */
    public void delete(UUID teamId, UUID roleId) {
        change(teamId, DELETE, change -> {
            var role = changeable(change, roleId);
            if (teams.roleInUse(teamId, roleId)) {
                throw ApiException.of(ErrorCode.CONFLICT, Message.ROLE_IN_USE);
            }
            // A removed member keeps the record of a role until that role is deleted.
            stored.forgetRemovedHolders(teamId, roleId);
            stored.delete(teamId, roleId);
            record("team.role_deleted", teamId, roleId, role.name(), role.permissions());
            return null;
        });
    }
}
