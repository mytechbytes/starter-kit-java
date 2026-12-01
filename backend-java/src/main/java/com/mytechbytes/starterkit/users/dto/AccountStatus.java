package com.mytechbytes.starterkit.users.dto;

import java.util.Locale;

/** Where an account stands. */
public enum AccountStatus {
    /** Registered, not yet verified. */
    PENDING,
    /** Added by an administrator, not yet accepted. */
    INVITED,
    ACTIVE,
    SUSPENDED,
    DEACTIVATED;

    public String stored() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static AccountStatus of(String stored) {
        return valueOf(stored.toUpperCase(Locale.ROOT));
    }
}
