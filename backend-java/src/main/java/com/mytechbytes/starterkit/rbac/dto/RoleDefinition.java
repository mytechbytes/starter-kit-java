package com.mytechbytes.starterkit.rbac.dto;

import java.util.List;
import java.util.UUID;

/**
 * A role of the installation: one users hold in the platform, or one every team shares. userCount is how many users, or
 * for a team role memberships, have it. A system role keeps its name; a locked one keeps its permissions too.
 */
public record RoleDefinition(UUID id, String name, String description, String scope, boolean system, boolean locked,
        List<String> permissions, long userCount) {
}
