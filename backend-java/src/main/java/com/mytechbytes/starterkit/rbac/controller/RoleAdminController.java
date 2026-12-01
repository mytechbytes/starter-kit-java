package com.mytechbytes.starterkit.rbac.controller;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.common.access.RequiresPermission;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.list.ListPage;
import com.mytechbytes.starterkit.common.list.ListQuery;
import com.mytechbytes.starterkit.common.list.Search;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.rbac.dto.CatalogueEntry;
import com.mytechbytes.starterkit.rbac.dto.RoleDefinition;
import com.mytechbytes.starterkit.rbac.dto.RoleDraft;
import com.mytechbytes.starterkit.rbac.service.RoleAdministration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin")
class RoleAdminController {

    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;

    record Words(String name, String description) {
    }

    record Granted(List<String> permissions) {
    }

    record Catalogue(List<CatalogueEntry> items) {
    }

    private final RoleAdministration roles;

    RoleAdminController(RoleAdministration roles) {
        this.roles = roles;
    }

    @RequiresPermission("platform:authorization.role.read")
    @GetMapping("/roles")
    ListPage<RoleDefinition> list(@RequestParam(required = false) String page,
            @RequestParam(required = false) String pageSize, @RequestParam(required = false) String sort,
            @RequestParam(required = false) String q, @RequestParam(required = false) String scope) {
        var query = ListQuery.of(page, pageSize, sort, "name", "userCount");
        if (scope != null && !scope.isEmpty() && !scope.equals("platform") && !scope.equals("team")) {
            throw ApiException.invalid(Map.of("scope", Message.CHOOSE_SCOPE), Message.CHOOSE_SCOPE);
        }
        var words = Search.of(q).toLowerCase(Locale.ROOT);
        Comparator<RoleDefinition> order = query.sort().equals("userCount")
                ? Comparator.comparingLong(RoleDefinition::userCount)
                : Comparator.comparing(role -> role.name().toLowerCase(Locale.ROOT));
        if (query.descending()) {
            order = order.reversed();
        }
        // There are as many roles as people have made, which is few: they are put in order here.
        var found = roles.list().stream()
                .filter(role -> scope == null || scope.isEmpty() || role.scope().equals(scope))
                .filter(role -> role.name().toLowerCase(Locale.ROOT).contains(words)
                        || role.description().toLowerCase(Locale.ROOT).contains(words))
                .sorted(order.thenComparing(RoleDefinition::id)).toList();
        var from = (int) Math.min((long) (query.page() - 1) * query.pageSize(), found.size());
        var to = Math.min(from + query.pageSize(), found.size());
        return ListPage.of(found.subList(from, to), found.size(), query);
    }

    @RequiresPermission("platform:authorization.role.create")
    @PostMapping(path = "/roles", consumes = JSON)
    @ResponseStatus(HttpStatus.CREATED)
    RoleDefinition create(@RequestBody RoleDraft in) {
        return roles.get(roles.create(in));
    }

    @RequiresPermission("platform:authorization.role.read")
    @GetMapping("/roles/{roleId}")
    RoleDefinition one(@PathVariable UUID roleId) {
        return roles.get(roleId);
    }

    @RequiresPermission("platform:authorization.role.update")
    @PatchMapping(path = "/roles/{roleId}", consumes = JSON)
    RoleDefinition rename(@PathVariable UUID roleId, @RequestBody Words in) {
        roles.rename(roleId, in.name(), in.description());
        return roles.get(roleId);
    }

    @RequiresPermission("platform:authorization.role.delete")
    @DeleteMapping("/roles/{roleId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID roleId) {
        roles.delete(roleId);
    }

    @RequiresPermission("platform:authorization.role.update")
    @PutMapping(path = "/roles/{roleId}/permissions", consumes = JSON)
    RoleDefinition setPermissions(@PathVariable UUID roleId, @RequestBody Granted in) {
        roles.setPermissions(roleId, in.permissions());
        return roles.get(roleId);
    }

    @RequiresPermission("platform:authorization.permission.read")
    @GetMapping("/permissions")
    Catalogue permissions() {
        return new Catalogue(roles.catalogue());
    }
}
