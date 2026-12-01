package com.mytechbytes.starterkit.maintenance.dto;

import java.time.Instant;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

/** The maintenance switch as it is told: to everyone, and to those who may switch it. */
public final class MaintenanceViews {

    private MaintenanceViews() {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Public(boolean enabled, Map<String, String> messages, Instant expectedEnd) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Detail(boolean enabled, Map<String, String> messages, Instant expectedEnd, Instant startedAt,
            Instant updatedAt, String updatedBy) {
    }

    public record Change(boolean enabled, Map<String, String> messages, Instant expectedEnd) {
    }
}
