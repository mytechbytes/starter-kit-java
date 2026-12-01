package com.mytechbytes.starterkit.admin.dto;

import java.util.Map;
import java.util.Optional;

/**
 * What a module keeps that the administrators' lists name. Each is a query written in the program, never made from
 * input.
 */
public interface RecordNames {

    /** By the target's type, a query giving the name of the row whose identifier is a.target_id. */
    default Map<String, String> targetNames() {
        return Map.of();
    }

    /** A query giving the name of the plan the team t.id is on; given by the module that keeps plans, if any. */
    default Optional<String> teamPlan() {
        return Optional.empty();
    }
}
