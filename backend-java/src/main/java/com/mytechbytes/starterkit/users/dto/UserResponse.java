package com.mytechbytes.starterkit.users.dto;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.ALWAYS)
public record UserResponse(UUID id, String name, String email, boolean emailVerified, String phone, UUID roleId,
        String roleName, String status, String jobTitle, String avatarUrl, Instant lastActiveAt, Instant createdAt) {

    /** An account holding a platform role; null role id for none. */
    public static UserResponse of(Account account, UUID roleId, String roleName) {
        return new UserResponse(account.id(), account.displayName(), account.email(),
                account.email() != null && account.emailVerifiedAt() != null, account.phone(), roleId, roleName,
                account.status().stored(), account.designation(),
                account.avatarId() == null ? null : "/api/v1/files/" + account.avatarId(), account.lastActiveAt(),
                account.createdAt());
    }
}
