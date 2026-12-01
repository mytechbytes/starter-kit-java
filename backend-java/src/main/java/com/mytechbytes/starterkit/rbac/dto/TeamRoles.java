package com.mytechbytes.starterkit.rbac.dto;

import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

/** A team's roles, and what a role may be made of. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record TeamRoles(List<Item> items, List<Permission> permissions) {

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Item(UUID id, String name, String description, boolean isShared, boolean isLocked,
            List<String> permissions, long memberCount, boolean assignable, boolean editable, boolean deletable) {
    }

    public record Permission(String permission, String module, String resource, String action, String label,
            boolean grantable) {
    }
}
