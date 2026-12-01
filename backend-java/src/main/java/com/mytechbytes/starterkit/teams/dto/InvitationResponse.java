package com.mytechbytes.starterkit.teams.dto;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

/** A line of the list of invitations. status is "pending", "expired", "accepted", "rejected" or "cancelled". */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record InvitationResponse(UUID id, String email, UUID roleId, String roleName, String status, String invitedBy,
        Instant expiresAt, int sentCount, Instant lastSentAt, Instant respondedAt, Instant createdAt) {
}
