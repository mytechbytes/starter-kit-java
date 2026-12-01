package com.mytechbytes.starterkit.users.service;

import java.util.Optional;
import java.util.regex.Pattern;

/** The form an email address must have. */
public final class EmailAddresses {

    private static final Pattern FORM = Pattern.compile(
            "[A-Za-z0-9!#$%&'*+/=?^_`{|}~-]+(\\.[A-Za-z0-9!#$%&'*+/=?^_`{|}~-]+)*@"
                    + "[\\p{L}\\p{N}]([\\p{L}\\p{N}-]*[\\p{L}\\p{N}])?(\\.[\\p{L}\\p{N}]([\\p{L}\\p{N}-]*[\\p{L}\\p{N}])?)+");

    private EmailAddresses() {
    }

    /** The address without surrounding spaces, or nothing where it is not one. */
    public static Optional<String> normalize(String value) {
        if (value == null) {
            return Optional.empty();
        }
        var email = value.strip();
        return email.length() <= 254 && FORM.matcher(email).matches() ? Optional.of(email) : Optional.empty();
    }
}
