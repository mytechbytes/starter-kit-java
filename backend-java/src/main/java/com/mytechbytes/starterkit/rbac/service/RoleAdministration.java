package com.mytechbytes.starterkit.rbac.service;

import com.mytechbytes.starterkit.common.modules.InstalledModule;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
import com.mytechbytes.starterkit.common.text.Text;
import com.mytechbytes.starterkit.rbac.dto.CatalogueEntry;
import com.mytechbytes.starterkit.rbac.dto.RoleDefinition;
import com.mytechbytes.starterkit.rbac.dto.RoleDraft;
import com.mytechbytes.starterkit.rbac.entity.Role;
import com.mytechbytes.starterkit.rbac.repository.PermissionRepository;
import com.mytechbytes.starterkit.rbac.repository.RoleAnnouncementRepository;
import com.mytechbytes.starterkit.rbac.repository.RoleRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The roles of the installation as administrators manage them: platform roles, and the team roles every team shares.
 * Whatever the address allowed, each change asks again, inside its transaction, what the caller holds: nobody puts into
 * a platform role, or takes out of one, what they lack.
 */
@Service
public class RoleAdministration {

    private static final String CREATE = "platform:authorization.role.create";
    private static final String UPDATE = "platform:authorization.role.update";
    private static final String DELETE = "platform:authorization.role.delete";
    /** Ownership passes with the team itself and is never part of a role someone makes. */
    private static final String OWNERSHIP = "team:teams.ownership.update";
    /** The headings the core's permissions are listed under; each module gives its own. */
    private static final Map<String, String> CORE_GROUPS = Map.ofEntries(Map.entry("audit", "Audit log"),
            Map.entry("authorization", "Roles"),
            Map.entry("dashboard", "Dashboard"),
            Map.entry("features", "Feature flags"),
            Map.entry("members", "Members"), Map.entry("notifications", "Messages"),
            Map.entry("profile", "Own profile"), Map.entry("security", "Own security"),
            Map.entry("settings", "Settings"), Map.entry("teams", "Teams"),
            Map.entry("translations", "Languages"), Map.entry("users", "Users"));

    private record Editor(UUID id, Set<String> held, UUID role) {

        /** Whether the editor has every platform permission among these. */
        boolean reaches(List<String> permissions) {
            return permissions.stream().allMatch(p -> !p.startsWith("platform:") || held.contains(p));
        }
    }

    private final RoleRepository roles;
    private final PermissionRepository permissions;
    private final RoleAnnouncementRepository announcements;
    private final RoleService service;
    private final RoleSettings settings;
    private final AuditRecorder audit;
    private final TransactionTemplate transaction;

    private final Map<String, String> groups;

    RoleAdministration(RoleRepository roles, PermissionRepository permissions,
            RoleAnnouncementRepository announcements, RoleService service, RoleSettings settings, AuditRecorder audit,
            TransactionTemplate transaction, List<InstalledModule> modules) {
        this.groups = new HashMap<>(CORE_GROUPS);
        modules.forEach(module -> module.permissionGroup().ifPresent(group -> groups.put(module.name(), group)));
        this.roles = roles;
        this.permissions = permissions;
        this.announcements = announcements;
        this.service = service;
        this.settings = settings;
        this.audit = audit;
        this.transaction = transaction;
    }

    /** The platform roles, then the team roles every team shares: built-in ones first, then by name. */
    @Transactional(readOnly = true)
    public List<RoleDefinition> list() {
        var held = new HashMap<UUID, List<String>>();
        for (var row : roles.sharedPermissions()) {
            held.computeIfAbsent((UUID) row[0], id -> new ArrayList<>()).add((String) row[1]);
        }
        return roles.shared().stream().map(row -> new RoleDefinition((UUID) row[0], (String) row[1], (String) row[2],
                (String) row[3], (Boolean) row[4], (Boolean) row[5],
                held.getOrDefault((UUID) row[0], List.of()), ((Number) row[6]).longValue())).toList();
    }

    /** One of the installation's roles. A team's own role is not one. */
    @Transactional(readOnly = true)
    public Optional<RoleDefinition> find(UUID id) {
        return list().stream().filter(role -> role.id().equals(id)).findFirst();
    }

    public RoleDefinition get(UUID id) {
        return find(id).orElseThrow(ApiException::notFound);
    }

    @Transactional(readOnly = true)
    public List<CatalogueEntry> catalogue() {
        return permissions.catalogue().stream().map(p -> new CatalogueEntry(p.name(),
                p.name().substring(0, p.name().indexOf(':')), p.module(), p.resource(), p.action(), p.label(),
                groups.getOrDefault(p.module(), p.module()))).toList();
    }

    private <T> T change(String needs, Function<Editor, T> work) {
        var caller = Principal.current().orElseThrow(ApiException::unauthorized).userId();
        return transaction.execute(status -> {
            service.holdAccess();
            var held = Set.copyOf(service.platformPermissions(caller));
            if (!held.contains(needs)) {
                throw ApiException.forbidden();
            }
            var own = service.platformRole(caller).map(role -> role.id()).orElse(null);
            return work.apply(new Editor(caller, held, own));
        });
    }

    private static ApiException refused(Message message) {
        return ApiException.of(ErrorCode.FORBIDDEN, message);
    }

    private static ApiException conflict(Message message) {
        return ApiException.of(ErrorCode.CONFLICT, message);
    }

    private static ApiException permissionProblem(Message message, Map<String, Object> values) {
        return ApiException.field("permissions", message, values);
    }

    /** Refuses to touch a platform role that can do more than the caller. */
    private static void within(Editor editor, RoleDefinition role) {
        if (role.scope().equals("platform") && !editor.reaches(role.permissions())) {
            throw refused(Message.ROLE_DOES_MORE);
        }
    }

    private record Words(String name, String description) {
    }

    private static Words words(String name, String description, Map<String, Text> problems) {
        var given = name == null ? "" : name.strip();
        var about = description == null ? "" : description.strip();
        var length = given.codePointCount(0, given.length());
        if (length == 0 || length > 40) {
            problems.put("name", Text.of(Message.MAX_40_NAME));
        }
        if (about.codePointCount(0, about.length()) > 200) {
            problems.put("description", Text.of(Message.MAX_200));
        }
        return new Words(given, about);
    }

    /** Checks the permissions asked for against the role's scope, and returns those it will hold. */
    private List<String> chosen(Editor editor, String scope, List<String> wanted) {
        var asked = wanted == null ? List.<String>of() : wanted;
        var known = catalogue().stream().map(CatalogueEntry::key).collect(java.util.stream.Collectors.toSet());
        for (var permission : asked) {
            if (permission == null || !known.contains(permission)) {
                throw permissionProblem(Message.NO_SUCH_PERMISSION, Map.of());
            }
            if (scope.equals("team") != permission.startsWith("team:")) {
                throw permissionProblem(Message.ROLE_CANNOT_HOLD, Map.of("scope", scope, "p", permission));
            }
            if (permission.equals(OWNERSHIP)) {
                throw permissionProblem(Message.OWNERSHIP_ALONE, Map.of());
            }
        }
        if (scope.equals("team")) {
            return TeamRoleService.completed(asked);
        }
        var out = new ArrayList<>(new TreeSet<>(asked));
        if (!editor.reaches(out)) {
            throw permissionProblem(Message.ONLY_YOUR_PERMISSIONS, Map.of());
        }
        return out;
    }

    private void store(Role role) {
        try {
            roles.saveAndFlush(role);
        } catch (DataIntegrityViolationException e) {
            if (Rows.brokenRule(e).orElse("").equals("roles_name_key")) {
                throw ApiException.invalid(Map.of("name", Message.ROLE_NAME_TAKEN), Message.ROLE_NAME_TAKEN);
            }
            throw e;
        }
    }

    private void grant(UUID roleId, String scope, List<String> granted) {
        roles.clearPermissions(roleId);
        for (var permission : granted) {
            var parts = permission.substring(permission.indexOf(':') + 1).split("\\.");
            var of = permission.substring(0, permission.indexOf(':'));
            if (roles.grantShared(roleId, scope, of, parts[0], parts[1], parts[2]) != 1) {
                throw new IllegalStateException("there is no permission " + permission);
            }
        }
    }

    private void record(String action, UUID roleId, String name, String scope, List<String> granted) {
        audit.record(new AuditEntry(AuditEntry.Category.ADMIN, action, "role", roleId, null,
                Map.of("name", name, "scope", scope, "permissions", granted)));
    }

    /** Makes a role of the installation. */
    public UUID create(RoleDraft draft) {
        var problems = new LinkedHashMap<String, Text>();
        var words = words(draft.name(), draft.description(), problems);
        var scope = draft.scope() == null ? "" : draft.scope();
        if (!scope.equals("platform") && !scope.equals("team")) {
            problems.put("scope", Text.of(Message.CHOOSE_SCOPE));
        }
        if (!problems.isEmpty()) {
            throw ApiException.invalidInputs(problems);
        }
        var id = Ids.next();
        return change(CREATE, editor -> {
            var granted = chosen(editor, scope, draft.permissions());
            store(Role.shared(id, scope, words.name(), words.description()));
            grant(id, scope, granted);
            record("role.created", id, words.name(), scope, granted);
            return id;
        });
    }

    /** Changes a role's name and description. A built-in role keeps its name. */
    public void rename(UUID id, String name, String description) {
        var problems = new LinkedHashMap<String, Text>();
        var words = words(name, description, problems);
        if (!problems.isEmpty()) {
            throw ApiException.invalidInputs(problems);
        }
        change(UPDATE, editor -> {
            var role = get(id);
            within(editor, role);
            if (role.system() && !words.name().equals(role.name())) {
                throw ApiException.invalid(Map.of("name", Message.BUILT_IN_NAME), Message.BUILT_IN_NAME);
            }
            var row = roles.findById(id).orElseThrow(ApiException::notFound);
            row.describe(words.name(), words.description());
            store(row);
            record("role.updated", id, words.name(), role.scope(), role.permissions());
            return null;
        });
    }

    /** Replaces what a role may do. Those who hold it have the new permissions at their next request. */
    public void setPermissions(UUID id, List<String> wanted) {
        change(UPDATE, editor -> {
            var role = get(id);
            if (role.locked()) {
                throw refused(Message.ROLE_FIXED);
            }
            if (role.id().equals(editor.role())) {
                throw refused(Message.OWN_ROLE);
            }
            within(editor, role);
            var granted = chosen(editor, role.scope(), wanted);
            if (role.id().equals(settings.defaultPlatformRole())
                    && granted.stream().anyMatch(p -> p.startsWith("platform:"))) {
                throw permissionProblem(Message.DEFAULT_ROLE_NO_PLATFORM, Map.of());
            }
            grant(id, role.scope(), granted);
            var added = granted.stream().filter(p -> !role.permissions().contains(p)).toList();
            var removed = role.permissions().stream().filter(p -> !granted.contains(p)).toList();
            if (!added.isEmpty() || !removed.isEmpty()) {
                announcements.announce(id, editor.id());
            }
            audit.record(new AuditEntry(AuditEntry.Category.ADMIN, "role.permissions_changed", "role", id, null,
                    Map.of("name", role.name(), "added", added, "removed", removed)));
            return null;
        });
    }

    /** Removes a role that came with nothing, is held by nobody and is chosen in no setting. */
    public void delete(UUID id) {
        change(DELETE, editor -> {
            var role = get(id);
            if (role.system()) {
                throw refused(Message.BUILT_IN_ROLE_STAYS);
            }
            within(editor, role);
            if (settings.referencedRoles().contains(id)) {
                throw conflict(Message.ROLE_IN_SETTINGS);
            }
            if (roles.held(id)) {
                throw conflict(Message.ROLE_STILL_HELD);
            }
            // What removed members and deleted users held of it goes with it.
            roles.forgetUserHolders(id);
            roles.forgetMemberHolders(id);
            roles.deleteShared(id);
            record("role.deleted", id, role.name(), role.scope(), role.permissions());
            return null;
        });
    }
}
