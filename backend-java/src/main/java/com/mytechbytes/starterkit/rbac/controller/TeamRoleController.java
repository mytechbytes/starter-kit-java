package com.mytechbytes.starterkit.rbac.controller;

import java.util.UUID;

import com.mytechbytes.starterkit.common.access.OpenToKeys;
import com.mytechbytes.starterkit.common.access.RequiresTeamPermission;
import com.mytechbytes.starterkit.rbac.dto.TeamRoles;
import com.mytechbytes.starterkit.rbac.service.TeamRoleService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** A team's roles. Every address asks for membership of the team it names. */
@RestController
@RequestMapping("/api/v1/teams/{teamId}/roles")
class TeamRoleController {

    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;

    private final TeamRoleService roles;

    TeamRoleController(TeamRoleService roles) {
        this.roles = roles;
    }

    @RequiresTeamPermission("team:authorization.role.read")
    @OpenToKeys
    @GetMapping
    TeamRoles list(@PathVariable UUID teamId) {
        return roles.list(teamId);
    }

    @RequiresTeamPermission("team:authorization.role.create")
    @PostMapping(consumes = JSON)
    @ResponseStatus(HttpStatus.CREATED)
    TeamRoles.Item create(@PathVariable UUID teamId, @RequestBody TeamRoleService.Input in) {
        return roles.one(teamId, roles.create(teamId, in));
    }

    @RequiresTeamPermission("team:authorization.role.update")
    @PatchMapping(path = "/{roleId}", consumes = JSON)
    TeamRoles.Item update(@PathVariable UUID teamId, @PathVariable UUID roleId,
            @RequestBody TeamRoleService.Input in) {
        roles.update(teamId, roleId, in);
        return roles.one(teamId, roleId);
    }

    @RequiresTeamPermission("team:authorization.role.delete")
    @DeleteMapping("/{roleId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID teamId, @PathVariable UUID roleId) {
        roles.delete(teamId, roleId);
    }
}
