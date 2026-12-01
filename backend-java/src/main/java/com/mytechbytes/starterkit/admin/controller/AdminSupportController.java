package com.mytechbytes.starterkit.admin.controller;

import java.util.UUID;

import com.mytechbytes.starterkit.admin.dto.AdminViews;
import com.mytechbytes.starterkit.admin.service.Removed;
import com.mytechbytes.starterkit.admin.service.SupportViews;
import com.mytechbytes.starterkit.common.access.RequiresPermission;
import com.mytechbytes.starterkit.common.list.ListPage;
import com.mytechbytes.starterkit.common.list.ListQuery;
import com.mytechbytes.starterkit.common.list.Search;
import com.mytechbytes.starterkit.security.controller.SessionCookies;
import com.mytechbytes.starterkit.teams.service.TeamAdministration;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Viewing the application as someone, and what was deleted. */
@RestController
@RequestMapping("/api/v1/admin")
class AdminSupportController {

    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;

    record View(String reason, String currentPassword) {
    }

    record Proof(String currentPassword) {
    }

    private final SupportViews views;
    private final Removed removed;
    private final TeamAdministration teams;
    private final SessionCookies cookies;

    AdminSupportController(SupportViews views, Removed removed, TeamAdministration teams, SessionCookies cookies) {
        this.views = views;
        this.removed = removed;
        this.teams = teams;
        this.cookies = cookies;
    }

    @RequiresPermission("platform:users.user.impersonate")
    @PostMapping(path = "/users/{userId}/view", consumes = JSON)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void view(@PathVariable UUID userId, @RequestBody View in, HttpServletResponse response) {
        cookies.setSupport(response, views.view(userId, in.reason(), in.currentPassword()));
    }

    @RequiresPermission("platform:users.user.read")
    @GetMapping("/deleted-users")
    ListPage<AdminViews.DeletedAccount> deletedAccounts(@RequestParam(required = false) String page,
            @RequestParam(required = false) String pageSize, @RequestParam(required = false) String sort,
            @RequestParam(required = false) String q) {
        return removed.accounts(Search.of(q), ListQuery.of(page, pageSize, sort, "-deletedAt", "name"));
    }

    @RequiresPermission("platform:users.user.delete")
    @PostMapping("/deleted-users/{userId}/restore")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void restoreAccount(@PathVariable UUID userId) {
        removed.restore(userId);
    }

    @RequiresPermission("platform:users.user.delete")
    @PostMapping(path = "/deleted-users/{userId}/erase", consumes = JSON)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void erase(@PathVariable UUID userId, @RequestBody Proof in) {
        removed.erase(userId, in.currentPassword());
    }

    @RequiresPermission("platform:teams.team.read")
    @GetMapping("/deleted-teams")
    ListPage<AdminViews.DeletedTeam> deletedTeams(@RequestParam(required = false) String page,
            @RequestParam(required = false) String pageSize, @RequestParam(required = false) String sort,
            @RequestParam(required = false) String q) {
        return removed.teams(Search.of(q), ListQuery.of(page, pageSize, sort, "-deletedAt", "name"));
    }

    @RequiresPermission("platform:teams.team.restore")
    @PostMapping("/deleted-teams/{teamId}/restore")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void restoreTeam(@PathVariable UUID teamId) {
        teams.restore(teamId);
    }
}
