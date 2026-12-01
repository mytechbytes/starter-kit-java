package com.mytechbytes.starterkit.onboarding.controller;

import java.util.UUID;

import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.access.RequiresPermission;
import com.mytechbytes.starterkit.common.access.RequiresTeamPermission;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.onboarding.dto.Checklist;
import com.mytechbytes.starterkit.onboarding.service.Checklists;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
class ChecklistController {

    private final Checklists checklists;

    ChecklistController(Checklists checklists) {
        this.checklists = checklists;
    }

    private static UUID caller() {
        return Principal.current().orElseThrow(ApiException::unauthorized).userId();
    }

    @RequiresPermission("own:profile.profile.read")
    @GetMapping("/onboarding")
    Checklist mine() {
        return checklists.mine(caller());
    }

    @RequiresPermission("own:profile.profile.update")
    @PostMapping("/onboarding/dismiss")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void dismissMine() {
        checklists.dismiss(caller(), null);
    }

    @RequiresTeamPermission("team:teams.team.read")
    @GetMapping("/teams/{teamId}/onboarding")
    Checklist team(@PathVariable UUID teamId) {
        return checklists.team(caller(), teamId);
    }

    @RequiresTeamPermission("team:teams.team.read")
    @PostMapping("/teams/{teamId}/onboarding/dismiss")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void dismissTeam(@PathVariable UUID teamId) {
        checklists.dismiss(caller(), teamId);
    }
}
