package com.mytechbytes.starterkit.rbac.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.rbac.dto.CatalogueEntry;
import com.mytechbytes.starterkit.rbac.dto.RoleView;
import com.mytechbytes.starterkit.rbac.dto.TeamRole;
import com.mytechbytes.starterkit.rbac.entity.PermissionEntity;
import com.mytechbytes.starterkit.rbac.entity.Role;
import com.mytechbytes.starterkit.rbac.entity.TeamMemberRole;
import com.mytechbytes.starterkit.rbac.entity.UserRole;
import com.mytechbytes.starterkit.rbac.repository.PermissionRepository;
import com.mytechbytes.starterkit.rbac.repository.RoleRepository;
import com.mytechbytes.starterkit.rbac.repository.TeamMemberRoleRepository;
import com.mytechbytes.starterkit.rbac.repository.UserRoleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Which roles people hold, and what those allow. */
@Service
public class RoleService {

    private final RoleRepository roles;
    private final UserRoleRepository userRoles;
    private final TeamMemberRoleRepository memberRoles;
    private final PermissionRepository permissions;

    RoleService(RoleRepository roles, UserRoleRepository userRoles, TeamMemberRoleRepository memberRoles,
            PermissionRepository permissions) {
        this.roles = roles;
        this.userRoles = userRoles;
        this.memberRoles = memberRoles;
        this.permissions = permissions;
    }

    private static RoleView view(Role role) {
        return new RoleView(role.id(), role.key(), role.name());
    }

    @Transactional(readOnly = true)
    public Optional<RoleView> byKey(String key) {
        return roles.findByKey(key).map(RoleService::view);
    }

    @Transactional(readOnly = true)
    public Optional<RoleView> platformRole(UUID userId) {
        return userRoles.findById(userId).flatMap(held -> roles.findById(held.roleId())).map(RoleService::view);
    }

    /** Gives an account its platform role. It checks no permission and records nothing: callers decide who may. */
    @Transactional
    public void assignPlatformRole(UUID userId, UUID roleId, UUID by) {
        var role = roles.findById(roleId).filter(found -> found.scope().equals("platform"))
                .orElseThrow(() -> new IllegalStateException("there is no platform role " + roleId));
        var held = userRoles.findById(userId);
        if (held.isPresent()) {
            held.get().change(role.id(), by);
        } else {
            userRoles.save(new UserRole(userId, role.id(), by));
        }
    }

    @Transactional
    public void assignTeamRole(UUID teamId, UUID memberId, UUID roleId, UUID by) {
        memberRoles.save(new TeamMemberRole(memberId, teamId, roleId, by));
    }

    /**
     * Whether a person is the only one left who may do everything. Called inside a change, it also makes changes to who
     * holds access wait for each other until the transaction ends, so that two holders cannot both leave at once.
     */
    @Transactional
    public boolean isLastAdministrator(UUID userId) {
        holdAccess();
        return userRoles.lastLockedHolder(userId);
    }

    @Transactional
    public void holdAccess() {
        roles.lockAccess();
    }

    /**
     * What a user's platform role holds, whether or not the account can use it now: what someone is trusted with, and so
     * what it takes to act on their account.
     */
    @Transactional(readOnly = true)
    public List<String> heldBy(UUID userId) {
        return userRoles.findById(userId).map(held -> permissions.of(held.roleId()).stream()
                .map(PermissionEntity::name).sorted().toList()).orElse(List.of());
    }

    /** The roles a team may use, with what each holds. */
    @Transactional(readOnly = true)
    public List<TeamRole> teamRoles(UUID teamId) {
        var held = new HashMap<UUID, List<String>>();
        for (var row : roles.permissionsUsableBy(teamId)) {
            held.computeIfAbsent((UUID) row[0], id -> new ArrayList<>()).add((String) row[1]);
        }
        return roles.usableBy(teamId).stream().map(row -> new TeamRole((UUID) row[0], (UUID) row[1], (String) row[2],
                (String) row[3], (Boolean) row[4], (Boolean) row[5], ((Number) row[6]).longValue(),
                held.getOrDefault((UUID) row[0], List.of()))).toList();
    }

    /** A role the team may use. A platform role, and another team's, are not found. */
    @Transactional(readOnly = true)
    public Optional<TeamRole> findTeamRole(UUID teamId, UUID roleId) {
        return teamRoles(teamId).stream().filter(role -> role.id().equals(roleId)).findFirst();
    }

    @Transactional(readOnly = true)
    public Optional<UUID> memberRole(UUID memberId) {
        return roles.roleOfMember(memberId);
    }

    @Transactional(readOnly = true)
    public List<String> platformPermissions(UUID userId) {
        if (Keys.of(userId).isPresent()) {
            return List.of();
        }
        return permissions.platformPermissionsOf(userId).stream().map(PermissionEntity::name).sorted().toList();
    }

    @Transactional(readOnly = true)
    public List<String> teamPermissions(UUID userId, UUID teamId) {
        var held = permissions.teamPermissionsOf(userId, teamId).stream().map(PermissionEntity::name).sorted();
        return Keys.of(userId).map(key -> key.teamId().equals(teamId)
                ? held.filter(key.permissions()::contains).toList() : List.<String>of()).orElseGet(held::toList);
    }

    /**
     * What a person can do in a team as things stand: nothing unless the account is in use, the team stands and they
     * are an active member of it.
     */
    @Transactional(readOnly = true)
    public List<String> heldInTeam(UUID userId, UUID teamId) {
        return permissions.isActiveMember(userId, teamId) ? teamPermissions(userId, teamId) : List.of();
    }

    /** The permissions a team role may hold, with what they mean. */
    @Transactional(readOnly = true)
    public List<CatalogueEntry> teamCatalogue() {
        return permissions.teamCatalogue().stream().map(p -> new CatalogueEntry(p.name(), "team", p.module(),
                p.resource(), p.action(), p.label(), p.module())).toList();
    }

    /** The teams in which a person may do something. */
    @Transactional(readOnly = true)
    public List<UUID> teamsHolding(UUID userId, String permission) {
        return permissions.teamsHolding(userId, permission);
    }

    /** Those in a team who may do something there. */
    @Transactional(readOnly = true)
    public List<UUID> membersHolding(UUID teamId, String permission) {
        return permissions.membersHolding(teamId, permission);
    }

    /** The role held through each of the given memberships, by the team it is in. */
    @Transactional(readOnly = true)
    public Map<UUID, RoleView> rolesOfMembers(List<UUID> memberIds) {
        var found = new HashMap<UUID, RoleView>();
        if (!memberIds.isEmpty()) {
            for (var row : roles.rolesOfMembers(memberIds)) {
                found.put((UUID) row[0], view((Role) row[1]));
            }
        }
        return found;
    }
}
