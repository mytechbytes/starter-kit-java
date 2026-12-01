package com.mytechbytes.starterkit.auth.dto;

import java.util.Locale;

/** Where a step of signing in or joining has led. */
public enum Outcome {
    SIGNED_IN,
    /** An email has been sent. */
    VERIFICATION_REQUIRED,
    /** A few details are still needed. */
    REGISTRATION_REQUIRED,
    /** An account exists: prove it is yours. */
    LINK_REQUIRED,
    LINKED,
    VERIFIED,
    /** A code from the authenticator app, or a passkey, is needed. */
    SECOND_STEP_REQUIRED;

    public String wire() {
        return this == SECOND_STEP_REQUIRED ? "mfa_required" : name().toLowerCase(Locale.ROOT);
    }
}
