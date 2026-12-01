package com.mytechbytes.starterkit.teams.dto;

import java.time.Instant;
import java.util.UUID;

/** One of a person's teams. */
public record Membership(UUID memberId, UUID teamId, String name, String slug, boolean personal, UUID logoId,
        Instant archivedAt) {
}
