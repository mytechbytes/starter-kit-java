package com.mytechbytes.starterkit.features.dto;

import java.util.List;
import java.util.UUID;

/** What to alter in a flag; what is null stays. */
public record FlagChange(Boolean enabled, String name, String description, Audience audience) {

    public record Audience(boolean targeted, List<UUID> planIds, List<UUID> teamIds, int percent) {
    }
}
