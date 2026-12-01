package com.mytechbytes.starterkit.teams.dto;

import java.time.Instant;
import java.util.UUID;

/** What an invitation offers, while it can still be accepted. */
public record Offer(UUID invitationId, String email, UUID teamId, String teamName, UUID roleId, String roleName,
        UUID invitedById, String invitedBy, Instant expiresAt) {
}
