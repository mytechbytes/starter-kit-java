package com.mytechbytes.starterkit.admin.controller;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.admin.dto.AdminViews;
import com.mytechbytes.starterkit.admin.dto.AuditFilter;
import com.mytechbytes.starterkit.admin.service.AuditBrowser;
import com.mytechbytes.starterkit.admin.service.Directory;
import com.mytechbytes.starterkit.admin.service.People;
import com.mytechbytes.starterkit.common.access.RequiresPermission;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.list.ListPage;
import com.mytechbytes.starterkit.common.list.ListQuery;
import com.mytechbytes.starterkit.common.list.Search;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.security.dto.SessionInfo;
import com.mytechbytes.starterkit.security.service.SessionService;
import com.mytechbytes.starterkit.users.dto.UserResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/users")
class AdminUserController {

    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;

    record Bulk(String action, List<UUID> ids) {
    }

    record Changed(int changed) {
    }

    record Proof(String currentPassword) {
    }

    record Recovery(String email, String currentPassword) {
    }

    record Items<T>(List<T> items) {
    }

    private final Directory directory;
    private final People people;
    private final AuditBrowser audit;
    private final SessionService sessions;

    AdminUserController(Directory directory, People people, AuditBrowser audit, SessionService sessions) {
        this.directory = directory;
        this.people = people;
        this.audit = audit;
        this.sessions = sessions;
    }

    @RequiresPermission("platform:users.user.read")
    @GetMapping
    ListPage<UserResponse> list(@RequestParam(required = false) String page,
            @RequestParam(required = false) String pageSize, @RequestParam(required = false) String sort,
            @RequestParam(required = false) String q, @RequestParam(required = false) String status,
            @RequestParam(required = false) String role) {
        var query = ListQuery.of(page, pageSize, sort, "name", "email", "roleName", "status", "lastActiveAt",
                "createdAt");
        return directory.people(Search.of(q),
                Filters.oneOf("status", status, "pending", "invited", "active", "suspended", "deactivated"),
                Filters.id("role", role), query);
    }

    @RequiresPermission("platform:users.user.create")
    @PostMapping(consumes = JSON)
    @ResponseStatus(HttpStatus.CREATED)
    AdminViews.UserDetail add(@RequestBody People.NewPerson in) {
        return people.detail(people.add(in));
    }

    // It asks for the permission to change accounts; deleting several asks for the permission to delete as well.
    @RequiresPermission("platform:users.user.read")
    @PostMapping(path = "/bulk", consumes = JSON)
    Changed bulk(@RequestBody Bulk in) {
        var action = switch (in.action() == null ? "" : in.action()) {
            case "activate" -> People.Action.ACTIVATE;
            case "suspend" -> People.Action.SUSPEND;
            case "deactivate" -> People.Action.DEACTIVATE;
            case "delete" -> People.Action.DELETE;
            case "invite" -> People.Action.INVITE;
            default -> throw ApiException.invalid(Map.of("action", Message.CHOOSE_OPTION), Message.CHOOSE_OPTION);
        };
        return new Changed(people.actOnAll(action, in.ids()));
    }

    @RequiresPermission("platform:users.user.read")
    @GetMapping("/{userId}")
    AdminViews.UserDetail one(@PathVariable UUID userId) {
        return people.detail(userId);
    }

    @RequiresPermission("platform:users.user.update")
    @PatchMapping(path = "/{userId}", consumes = JSON)
    AdminViews.UserDetail update(@PathVariable UUID userId, @RequestBody People.Changes in) {
        var proposed = people.update(userId, in);
        return people.detail(userId).proposed(proposed);
    }

    @RequiresPermission("platform:users.user.delete")
    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID userId) {
        people.act(People.Action.DELETE, userId);
    }

    private void act(String action, UUID userId) {
        people.act(People.Action.valueOf(action.replace('-', '_').toUpperCase(Locale.ROOT)), userId);
    }

    @RequiresPermission("platform:users.user.update")
    @PostMapping("/{userId}/activate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void activate(@PathVariable UUID userId) {
        act("activate", userId);
    }

    @RequiresPermission("platform:users.user.update")
    @PostMapping("/{userId}/suspend")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void suspend(@PathVariable UUID userId) {
        act("suspend", userId);
    }

    @RequiresPermission("platform:users.user.update")
    @PostMapping("/{userId}/deactivate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deactivate(@PathVariable UUID userId) {
        act("deactivate", userId);
    }

    @RequiresPermission("platform:users.user.update")
    @PostMapping("/{userId}/invite")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void invite(@PathVariable UUID userId) {
        act("invite", userId);
    }

    @RequiresPermission("platform:users.user.update")
    @PostMapping("/{userId}/password-reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void passwordReset(@PathVariable UUID userId) {
        act("password-reset", userId);
    }

    @RequiresPermission("platform:users.user.update")
    @PostMapping("/{userId}/confirmation")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void confirmation(@PathVariable UUID userId) {
        act("confirmation", userId);
    }

    @RequiresPermission("platform:users.user.update")
    @PostMapping("/{userId}/sign-out")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void signOut(@PathVariable UUID userId) {
        act("sign-out", userId);
    }

    @RequiresPermission("platform:users.user.recover")
    @PostMapping(path = "/{userId}/two-step-off", consumes = JSON)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void turnOffSecondStep(@PathVariable UUID userId, @RequestBody Proof in) {
        people.turnOffSecondStep(userId, in.currentPassword());
    }

    @RequiresPermission("platform:users.user.recover")
    @PostMapping(path = "/{userId}/recovery", consumes = JSON)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void recover(@PathVariable UUID userId, @RequestBody Recovery in) {
        people.recover(userId, in.email(), in.currentPassword());
    }

    @RequiresPermission("platform:users.user.read")
    @GetMapping("/{userId}/teams")
    Items<AdminViews.UserTeam> teams(@PathVariable UUID userId) {
        return new Items<>(directory.teamsOf(userId));
    }

    @RequiresPermission("platform:users.user.read")
    @GetMapping("/{userId}/sessions")
    Items<SessionInfo> sessions(@PathVariable UUID userId) {
        directory.existing(userId);
        return new Items<>(sessions.list(userId, null));
    }

    @RequiresPermission("platform:users.user.read")
    @GetMapping("/{userId}/activity")
    ListPage<AdminViews.Activity> activity(@PathVariable UUID userId, @RequestParam(required = false) String page,
            @RequestParam(required = false) String pageSize, @RequestParam(required = false) String sort) {
        directory.existing(userId);
        return audit.activity(AuditFilter.about(userId), ListQuery.of(page, pageSize, sort, "-at"));
    }
}
