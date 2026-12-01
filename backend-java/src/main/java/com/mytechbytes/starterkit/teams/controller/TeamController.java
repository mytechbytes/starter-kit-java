package com.mytechbytes.starterkit.teams.controller;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.auth.service.Confirmation;
import com.mytechbytes.starterkit.common.access.RequiresPermission;
import com.mytechbytes.starterkit.common.access.OpenToKeys;
import com.mytechbytes.starterkit.common.access.RequiresTeamPermission;
import com.mytechbytes.starterkit.common.access.SignedIn;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.list.ListPage;
import com.mytechbytes.starterkit.common.list.ListQuery;
import com.mytechbytes.starterkit.common.list.Search;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.teams.dto.TeamDetail;
import com.mytechbytes.starterkit.teams.dto.TeamResponse;
import com.mytechbytes.starterkit.teams.service.TeamManagement;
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
import org.springframework.web.multipart.MultipartFile;

/** Teams. Every address naming one asks for membership of that team. */
@RestController
@RequestMapping("/api/v1/teams")
class TeamController {

    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;
    private static final long MAX_UPLOAD = 5L << 20;

    record NewTeam(String name, String description) {
    }

    record Proof(String currentPassword) {
    }

    record Transfer(UUID memberId, String currentPassword) {
    }

    private final TeamManagement teams;
    private final Confirmation confirmation;

    TeamController(TeamManagement teams, Confirmation confirmation) {
        this.teams = teams;
        this.confirmation = confirmation;
    }

    @SignedIn
    @GetMapping
    ListPage<TeamResponse> list(@RequestParam(required = false) String page,
            @RequestParam(required = false) String pageSize, @RequestParam(required = false) String sort,
            @RequestParam(required = false) String q, @RequestParam(required = false) String status) {
        var query = ListQuery.of(page, pageSize, sort, "name", "createdAt");
        return teams.mine(Search.of(q), Filters.oneOf("status", status, "active", "archived"), query);
    }

    @RequiresPermission("own:teams.team.create")
    @PostMapping(consumes = JSON)
    @ResponseStatus(HttpStatus.CREATED)
    TeamDetail create(@RequestBody NewTeam in) {
        return teams.view(teams.createOwn(in.name(), in.description()));
    }

    @RequiresTeamPermission("team:teams.team.read")
    @OpenToKeys
    @GetMapping("/{teamId}")
    TeamDetail show(@PathVariable UUID teamId) {
        return teams.view(teamId);
    }

    @RequiresTeamPermission("team:teams.team.update")
    @OpenToKeys
    @PatchMapping(path = "/{teamId}", consumes = JSON)
    TeamDetail update(@PathVariable UUID teamId, @RequestBody TeamManagement.Changes in) {
        teams.update(teamId, in);
        return teams.view(teamId);
    }

    @RequiresTeamPermission("team:teams.team.delete")
    @DeleteMapping(path = "/{teamId}", consumes = JSON)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID teamId, @RequestBody Proof in) {
        confirmation.require(in.currentPassword());
        teams.delete(teamId);
    }

    @RequiresTeamPermission("team:teams.team.delete")
    @PostMapping("/{teamId}/archive")
    TeamDetail archive(@PathVariable UUID teamId) {
        teams.setArchived(teamId, true);
        return teams.view(teamId);
    }

    @RequiresTeamPermission("team:teams.team.delete")
    @PostMapping("/{teamId}/restore")
    TeamDetail restore(@PathVariable UUID teamId) {
        teams.setArchived(teamId, false);
        return teams.view(teamId);
    }

    @RequiresTeamPermission("team:teams.ownership.update")
    @PostMapping(path = "/{teamId}/ownership", consumes = JSON)
    TeamDetail transfer(@PathVariable UUID teamId, @RequestBody Transfer in) {
        confirmation.require(in.currentPassword());
        teams.transfer(teamId, in.memberId());
        return teams.view(teamId);
    }

    @RequiresTeamPermission("team:teams.team.update")
    @PostMapping(path = "/{teamId}/logo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    TeamDetail logo(@PathVariable UUID teamId, @RequestParam(name = "picture", required = false) MultipartFile picture)
            throws IOException {
        if (picture == null) {
            throw ApiException.invalid(Map.of("picture", Message.CHOOSE_PICTURE), Message.CHOOSE_PICTURE);
        }
        if (picture.getSize() > MAX_UPLOAD) {
            throw ApiException.invalid(Map.of("picture", Message.PICTURE_SIZE), Message.PICTURE_SIZE);
        }
        teams.setLogo(teamId, picture.getBytes());
        return teams.view(teamId);
    }

    @RequiresTeamPermission("team:teams.team.update")
    @DeleteMapping("/{teamId}/logo")
    TeamDetail removeLogo(@PathVariable UUID teamId) {
        teams.removeLogo(teamId);
        return teams.view(teamId);
    }
}
