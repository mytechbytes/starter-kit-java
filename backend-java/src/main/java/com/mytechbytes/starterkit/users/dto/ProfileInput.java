package com.mytechbytes.starterkit.users.dto;

import java.util.Map;

/** A profile as a person fills it in. An empty value clears what may be empty. */
public record ProfileInput(String firstName, String lastName, String name, String jobTitle, String company,
        String timezone, String language, String country, String address, String city, String postcode,
        String dateOfBirth, Map<String, String> customFields) {

    private static String text(String value) {
        return value == null ? "" : value;
    }

    public ProfileInput {
        firstName = text(firstName);
        lastName = text(lastName);
        name = text(name);
        jobTitle = text(jobTitle);
        company = text(company);
        timezone = text(timezone);
        language = text(language);
        country = text(country);
        address = text(address);
        city = text(city);
        postcode = text(postcode);
        dateOfBirth = text(dateOfBirth);
        customFields = customFields == null ? Map.of() : customFields;
    }
}
