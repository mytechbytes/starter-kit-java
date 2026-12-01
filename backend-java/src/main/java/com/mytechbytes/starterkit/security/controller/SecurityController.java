package com.mytechbytes.starterkit.security.controller;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.access.RequiresPermission;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.list.ListPage;
import com.mytechbytes.starterkit.common.list.ListQuery;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.security.dto.LoginEntry;
import com.mytechbytes.starterkit.security.dto.SecurityEvent;
import com.mytechbytes.starterkit.security.dto.SessionInfo;
import com.mytechbytes.starterkit.security.service.SecurityHistory;
import com.mytechbytes.starterkit.security.service.SessionService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Where one is signed in and what has happened to one's account. */
@RestController
@RequestMapping("/api/v1/security")
class SecurityController {

    private static final String READ = "own:security.security.read";
    private static final String UPDATE = "own:security.security.update";

    private final SessionService sessions;
    private final SecurityHistory history;

    SecurityController(SessionService sessions, SecurityHistory history) {
        this.sessions = sessions;
        this.history = history;
    }

    private static Principal caller() {
        return Principal.current().orElseThrow(ApiException::unauthorized);
    }

    @RequiresPermission(READ)
    @GetMapping("/sessions")
    Map<String, List<SessionInfo>> list() {
        var who = caller();
        return Map.of("items", sessions.list(who.userId(), who.sessionId()));
    }

    @RequiresPermission(UPDATE)
    @DeleteMapping("/sessions/{sessionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revoke(@PathVariable UUID sessionId) {
        if (!sessions.revokeOwn(caller().userId(), sessionId)) {
            throw ApiException.notFound();
        }
    }

    @RequiresPermission(READ)
    @GetMapping("/logins")
    ListPage<LoginEntry> logins(@RequestParam(required = false) String page,
            @RequestParam(required = false) String pageSize, @RequestParam(required = false) String sort,
            @RequestParam(required = false) String status) {
        var query = ListQuery.of(page, pageSize, sort, "-at");
        Boolean success = null;
        if (status != null && !status.isEmpty()) {
            if (!status.equals("succeeded") && !status.equals("failed")) {
                throw ApiException.invalid(Map.of("status", Message.SUCCEEDED_OR_FAILED), Message.SUCCEEDED_OR_FAILED);
            }
            success = status.equals("succeeded");
        }
        return history.logins(caller().userId(), success, query);
    }

    @RequiresPermission(READ)
    @GetMapping("/activity")
    ListPage<SecurityEvent> activity(@RequestParam(required = false) String page,
            @RequestParam(required = false) String pageSize, @RequestParam(required = false) String sort) {
        return history.events(caller().userId(), ListQuery.of(page, pageSize, sort, "-at"));
    }
}
