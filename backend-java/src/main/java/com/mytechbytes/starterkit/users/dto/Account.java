package com.mytechbytes.starterkit.users.dto;

import java.time.Instant;
import java.util.UUID;

/** A user together with the parts of the profile that lists and menus show. */
public record Account(UUID id, String email, Instant emailVerifiedAt, String phone, AccountStatus status, String firstName,
        String lastName, String displayName, String designation, UUID avatarId, Instant lastActiveAt, Instant createdAt,
        String timezone, String language) {
}
