package com.mytechbytes.starterkit.rbac.dto;

import java.util.List;

/** A new role as someone describes it. */
public record RoleDraft(String scope, String name, String description, List<String> permissions) {
}
