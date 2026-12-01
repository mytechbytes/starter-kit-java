package com.mytechbytes.starterkit.teams.controller;

import java.util.UUID;

import com.mytechbytes.starterkit.common.access.OpenToKeys;
import com.mytechbytes.starterkit.common.access.RequiresTeamPermission;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.list.ListPage;
import com.mytechbytes.starterkit.common.list.ListQuery;
import com.mytechbytes.starterkit.common.list.Search;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.teams.dto.InvitationResponse;
import com.mytechbytes.starterkit.teams.dto.PeopleQuery;
import com.mytechbytes.starterkit.teams.dto.PersonResponse;
import com.mytechbytes.starterkit.teams.service.TeamInvitations;
import com.mytechbytes.starterkit.teams.service.TeamMembers;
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

/** A team's members and invitations. Every address asks for membership of the team it names. */
@RestController
@RequestMapping("/api/v1/teams/{teamId}")
class TeamMemberController {

    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;

    record Add(String email, UUID roleId) {
    }

    record RoleOf(UUID roleId) {
    }

    record Invite(String email, UUID roleId, int expiresInDays) {
    }

    private final TeamMembers members;
    private final TeamInvitations invitations;

    TeamMemberController(TeamMembers members, TeamInvitations invitations) {
        this.members = members;
        this.invitations = invitations;
    }

    private static UUID role(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw ApiException.invalid(java.util.Map.of("roleId", Message.ROLE_OF_TEAM), Message.ROLE_OF_TEAM);
        }
    }

    @RequiresTeamPermission("team:members.member.read")
    @OpenToKeys
    @GetMapping("/members")
    ListPage<PersonResponse> list(@PathVariable UUID teamId, @RequestParam(required = false) String page,
            @RequestParam(required = false) String pageSize, @RequestParam(required = false) String sort,
            @RequestParam(required = false) String q, @RequestParam(required = false) String status,
            @RequestParam(required = false) String roleId) {
        var query = ListQuery.of(page, pageSize, sort, "name", "role", "status", "joinedAt");
        return members.list(teamId, new PeopleQuery(Search.of(q),
                Filters.oneOf("status", status, "active", "suspended", "removed", "invited", "expired"), role(roleId),
                query));
    }

    @RequiresTeamPermission("team:members.member.create")
    @OpenToKeys
    @PostMapping(path = "/members", consumes = JSON)
    @ResponseStatus(HttpStatus.CREATED)
    PersonResponse add(@PathVariable UUID teamId, @RequestBody Add in) {
        return members.one(teamId, members.addExisting(teamId, in.email(), in.roleId()));
    }

    @RequiresTeamPermission("team:members.member.read")
    @OpenToKeys
    @GetMapping("/members/{memberId}")
    PersonResponse one(@PathVariable UUID teamId, @PathVariable UUID memberId) {
        return members.one(teamId, memberId);
    }

    @RequiresTeamPermission("team:members.member.update")
    @OpenToKeys
    @PatchMapping(path = "/members/{memberId}", consumes = JSON)
    PersonResponse changeRole(@PathVariable UUID teamId, @PathVariable UUID memberId, @RequestBody RoleOf in) {
        members.changeRole(teamId, memberId, in.roleId());
        return members.one(teamId, memberId);
    }

    @RequiresTeamPermission("team:members.member.update")
    @OpenToKeys
    @PostMapping("/members/{memberId}/suspend")
    PersonResponse suspend(@PathVariable UUID teamId, @PathVariable UUID memberId) {
        members.setSuspended(teamId, memberId, true);
        return members.one(teamId, memberId);
    }

    @RequiresTeamPermission("team:members.member.update")
    @OpenToKeys
    @PostMapping("/members/{memberId}/reactivate")
    PersonResponse reactivate(@PathVariable UUID teamId, @PathVariable UUID memberId) {
        members.setSuspended(teamId, memberId, false);
        return members.one(teamId, memberId);
    }

    @RequiresTeamPermission("team:members.member.remove")
    @OpenToKeys
    @DeleteMapping("/members/{memberId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@PathVariable UUID teamId, @PathVariable UUID memberId) {
        members.remove(teamId, memberId);
    }

    @RequiresTeamPermission("team:teams.team.read")
    @PostMapping("/leave")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void leave(@PathVariable UUID teamId) {
        members.leave(teamId);
    }

    @RequiresTeamPermission("team:members.member.read")
    @OpenToKeys
    @GetMapping("/invitations")
    ListPage<InvitationResponse> invitations(@PathVariable UUID teamId, @RequestParam(required = false) String page,
            @RequestParam(required = false) String pageSize, @RequestParam(required = false) String sort,
            @RequestParam(required = false) String q, @RequestParam(required = false) String status,
            @RequestParam(required = false) String roleId) {
        var query = ListQuery.of(page, pageSize, sort, "-createdAt", "email", "expiresAt", "status");
        return invitations.list(teamId, new PeopleQuery(Search.of(q),
                Filters.oneOf("status", status, "pending", "expired", "accepted", "rejected", "cancelled"),
                role(roleId), query));
    }

    @RequiresTeamPermission("team:members.member.invite")
    @OpenToKeys
    @PostMapping(path = "/invitations", consumes = JSON)
    @ResponseStatus(HttpStatus.CREATED)
    InvitationResponse invite(@PathVariable UUID teamId, @RequestBody Invite in) {
        return invitations.one(teamId,
                invitations.invite(teamId, in.email(), in.roleId(), in.expiresInDays()));
    }

    @RequiresTeamPermission("team:members.member.invite")
    @OpenToKeys
    @PostMapping("/invitations/{invitationId}/resend")
    InvitationResponse resend(@PathVariable UUID teamId, @PathVariable UUID invitationId) {
        invitations.resend(teamId, invitationId);
        return invitations.one(teamId, invitationId);
    }

    @RequiresTeamPermission("team:members.member.invite")
    @OpenToKeys
    @DeleteMapping("/invitations/{invitationId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancel(@PathVariable UUID teamId, @PathVariable UUID invitationId) {
        invitations.cancel(teamId, invitationId);
    }
}
