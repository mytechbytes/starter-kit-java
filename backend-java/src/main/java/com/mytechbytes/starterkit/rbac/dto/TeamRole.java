package com.mytechbytes.starterkit.rbac.dto;

import java.util.List;
import java.util.UUID;

/**
 * A role as one team may use it. teamId is null for a role every team shares, which none of them may change. locked
 * marks the owner's, which only ownership gives. members is how many in the team hold it.
 */
public record TeamRole(UUID id, UUID teamId, String name, String description, boolean system, boolean locked,
        long members, List<String> permissions) {

    public boolean shared() {
        return teamId == null;
    }
}
