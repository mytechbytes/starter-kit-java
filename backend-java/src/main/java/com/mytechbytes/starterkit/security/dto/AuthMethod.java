package com.mytechbytes.starterkit.security.dto;

import java.util.Locale;

/** How someone signed in. */
public enum AuthMethod {
    PASSWORD, OTP, GOOGLE, MICROSOFT, APPLE, PASSKEY;

    public String stored() {
        return name().toLowerCase(Locale.ROOT);
    }
}
