package com.mytechbytes.starterkit.features.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A feature and whether it is on. Where targeted, it is on only for the teams named, those on a plan named, and a share
 * of all teams. updatedAt and updatedBy say who last changed it; empty for a built-in feature never switched.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record Flag(String key, String name, String description, boolean enabled, boolean builtIn, Instant updatedAt,
        String updatedBy, boolean targeted, List<UUID> planIds, List<UUID> teamIds, int percent) {
}
