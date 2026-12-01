package com.mytechbytes.starterkit.rbac.dto;

/** A permission with what it means. key is such as "platform:users.user.read". */
public record CatalogueEntry(String key, String scope, String module, String resource, String action, String label,
        String group) {
}
