package com.mytechbytes.starterkit.auth.dto;

/** What a person says about themselves when joining. */
public record Details(String firstName, String lastName, String email, String company, String jobTitle, String country,
        boolean acceptTerms) {

    public Details {
        firstName = strip(firstName);
        lastName = strip(lastName);
        email = strip(email);
        company = strip(company);
        jobTitle = strip(jobTitle);
        country = strip(country).toUpperCase(java.util.Locale.ROOT);
    }

    private static String strip(String value) {
        return value == null ? "" : value.strip();
    }

    public Details withEmail(String address) {
        return new Details(firstName, lastName, address, company, jobTitle, country, acceptTerms);
    }
}
