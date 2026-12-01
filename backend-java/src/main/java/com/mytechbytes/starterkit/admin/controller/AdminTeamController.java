package com.mytechbytes.starterkit.admin.controller;

import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.admin.dto.AdminViews;
import com.mytechbytes.starterkit.admin.service.Directory;
import com.mytechbytes.starterkit.common.access.RequiresPermission;
import com.mytechbytes.starterkit.common.list.ListPage;
import com.mytechbytes.starterkit.common.list.ListQuery;
import com.mytechbytes.starterkit.common.list.Search;
import com.mytechbytes.starterkit.teams.service.TeamAdministration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Any team, for the installation's administrators. Membership of it is not asked for. */
@RestController
@RequestMapping("/api/v1/admin/teams")
class AdminTeamController {

    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;

    record Add(String email, UUID roleId) {
    }

    record Owner(UUID memberId) {
    }

    record Roles(List<TeamAdministration.RoleChoice> items) {
    }

    private final Directory directory;
    private final TeamAdministration teams;

    AdminTeamController(Directory directory, TeamAdministration teams) {
        this.directory = directory;
        this.teams = teams;
    }

    @RequiresPermission("platform:teams.team.read")
    @GetMapping
    ListPage<AdminViews.Team> list(@RequestParam(required = false) String page,
            @RequestParam(required = false) String pageSize, @RequestParam(required = false) String sort,
            @RequestParam(required = false) String q, @RequestParam(required = false) String status) {
        var query = ListQuery.of(page, pageSize, sort, "name", "members", "createdAt");
        return directory.teams(Search.of(q), Filters.oneOf("status", status, "active", "archived"), query);
    }

    @RequiresPermission("platform:teams.team.read")
    @GetMapping("/{teamId}")
    AdminViews.Team one(@PathVariable UUID teamId) {
        return directory.team(teamId);
    }

    @RequiresPermission("platform:teams.team.delete")
    @DeleteMapping("/{teamId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID teamId) {
        teams.delete(teamId);
    }

    @RequiresPermission("platform:teams.team.read")
    @GetMapping("/{teamId}/members")
    ListPage<AdminViews.Holder> members(@PathVariable UUID teamId, @RequestParam(required = false) String page,
            @RequestParam(required = false) String pageSize, @RequestParam(required = false) String sort,
            @RequestParam(required = false) String q) {
        directory.team(teamId);
        return directory.holders(true, null, teamId, Search.of(q),
                ListQuery.of(page, pageSize, sort, "name", "team"));
    }

    @RequiresPermission("platform:teams.team.update")
    @PostMapping(path = "/{teamId}/members", consumes = JSON)
    AdminViews.Team addMember(@PathVariable UUID teamId, @RequestBody Add in) {
        teams.addMember(teamId, in.email(), in.roleId());
        return directory.team(teamId);
    }

    @RequiresPermission("platform:teams.team.update")
    @DeleteMapping("/{teamId}/members/{memberId}")
    AdminViews.Team removeMember(@PathVariable UUID teamId, @PathVariable UUID memberId) {
        teams.removeMember(teamId, memberId);
        return directory.team(teamId);
    }

    @RequiresPermission("platform:teams.team.read")
    @GetMapping("/{teamId}/roles")
    Roles roles(@PathVariable UUID teamId) {
        directory.team(teamId);
        return new Roles(teams.roles(teamId));
    }

    @RequiresPermission("platform:teams.team.update")
    @PostMapping("/{teamId}/archive")
    AdminViews.Team archive(@PathVariable UUID teamId) {
        teams.setArchived(teamId, true);
        return directory.team(teamId);
    }

    @RequiresPermission("platform:teams.team.update")
    @PostMapping("/{teamId}/restore")
    AdminViews.Team restore(@PathVariable UUID teamId) {
        teams.setArchived(teamId, false);
        return directory.team(teamId);
    }

    @RequiresPermission("platform:teams.team.update")
    @PostMapping(path = "/{teamId}/owner", consumes = JSON)
    AdminViews.Team transfer(@PathVariable UUID teamId, @RequestBody Owner in) {
        teams.transfer(teamId, in.memberId());
        return directory.team(teamId);
    }
}
