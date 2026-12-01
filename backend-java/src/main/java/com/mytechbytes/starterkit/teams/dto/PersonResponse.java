package com.mytechbytes.starterkit.teams.dto;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

/** A line of a team's list of members: a membership, or an invitation not yet answered. The id is of that kind. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record PersonResponse(UUID id, String kind, UUID userId, String name, String email, String avatarUrl,
        String status, UUID roleId, String roleName, boolean isOwner, boolean isYou, boolean manageable,
        Instant joinedAt, Instant expiresAt, Instant suspendedAt, Instant removedAt, String addedBy,
        Instant lastActiveAt) {
}
