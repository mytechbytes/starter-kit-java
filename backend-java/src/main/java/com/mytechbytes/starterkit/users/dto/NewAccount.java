package com.mytechbytes.starterkit.users.dto;

/**
 * What is needed to make an account. Empty strings are "not given". phone is in international form and already shown to
 * be the person's.
 */
public record NewAccount(String email, boolean emailVerified, AccountStatus status, String firstName, String lastName,
        String displayName, String designation, String company, String country, String phone, String timezone,
        String language) {
}
