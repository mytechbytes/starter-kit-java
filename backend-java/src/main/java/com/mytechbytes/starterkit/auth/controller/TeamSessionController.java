package com.mytechbytes.starterkit.auth.controller;

import java.util.UUID;

import com.mytechbytes.starterkit.auth.dto.Responses;
import com.mytechbytes.starterkit.auth.service.SessionViews;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.access.RequiresTeamPermission;
import com.mytechbytes.starterkit.common.error.ApiException;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** Choosing the team one works in. */
@RestController
class TeamSessionController {

    private final SessionViews views;

    TeamSessionController(SessionViews views) {
        this.views = views;
    }

    @RequiresTeamPermission("team:teams.team.read")
    @PostMapping("/api/v1/teams/{teamId}/switch")
    Responses.Session switchTo(@PathVariable UUID teamId) {
        return views.switchTo(Principal.current().orElseThrow(ApiException::unauthorized), teamId);
    }
}
