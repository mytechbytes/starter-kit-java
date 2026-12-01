package com.mytechbytes.starterkit.teams.controller;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.common.access.OpenToAll;
import com.mytechbytes.starterkit.common.access.SignedIn;
import com.mytechbytes.starterkit.teams.dto.Offer;
import com.mytechbytes.starterkit.teams.service.TeamInvitations;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Invitations as the person invited meets them. Whoever holds an invitation's link may look at it and decline it;
 * accepting is for the person it names. Someone signed in also finds the invitations to their own address.
 */
@RestController
@RequestMapping("/api/v1/team-invitations")
class InvitationController {

    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;

    record Link(String token) {
    }

    record Shown(String email, UUID teamId, String teamName, String roleName, String invitedBy, Instant expiresAt,
            boolean hasAccount) {
    }

    record Mine(UUID id, UUID teamId, String teamName, String roleName, String invitedBy, Instant expiresAt) {
    }

    private final TeamInvitations invitations;

    InvitationController(TeamInvitations invitations) {
        this.invitations = invitations;
    }

    @OpenToAll
    @PostMapping(path = "/check", consumes = JSON)
    Shown check(@RequestBody Link in) {
        Offer offer = invitations.look(in.token());
        return new Shown(offer.email(), offer.teamId(), offer.teamName(), offer.roleName(), offer.invitedBy(),
                offer.expiresAt(), invitations.hasAccount(offer.email()));
    }

    @OpenToAll
    @PostMapping(path = "/reject", consumes = JSON)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reject(@RequestBody Link in) {
        invitations.reject(in.token());
    }

    @SignedIn
    @PostMapping(path = "/accept", consumes = JSON)
    Map<String, UUID> accept(@RequestBody Link in) {
        return Map.of("teamId", invitations.accept(in.token()));
    }

    @SignedIn
    @GetMapping
    Map<String, List<Mine>> mine() {
        return Map.of("items", invitations.mine().stream().map(o -> new Mine(o.invitationId(), o.teamId(),
                o.teamName(), o.roleName(), o.invitedBy(), o.expiresAt())).toList());
    }

    @SignedIn
    @PostMapping("/{invitationId}/accept")
    Map<String, UUID> acceptMine(@PathVariable UUID invitationId) {
        return Map.of("teamId", invitations.answerMine(invitationId, true));
    }

    @SignedIn
    @PostMapping("/{invitationId}/reject")
    ResponseEntity<Void> rejectMine(@PathVariable UUID invitationId) {
        invitations.answerMine(invitationId, false);
        return ResponseEntity.noContent().build();
    }
}
