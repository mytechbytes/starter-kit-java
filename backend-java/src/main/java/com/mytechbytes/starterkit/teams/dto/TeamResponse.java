package com.mytechbytes.starterkit.teams.dto;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

/** A team as one of its members sees it. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record TeamResponse(UUID id, String name, String slug, String description, String logoUrl, boolean isPersonal,
        boolean isOwner, String ownerName, UUID roleId, String roleName, long memberCount, Instant archivedAt,
        Instant joinedAt, Instant createdAt) {
}
