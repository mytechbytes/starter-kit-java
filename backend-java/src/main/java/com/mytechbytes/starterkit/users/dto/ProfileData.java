package com.mytechbytes.starterkit.users.dto;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/** What an account stores about its person beyond what every list shows. custom is by the field's key. */
public record ProfileData(String firstName, String lastName, String displayName, String jobTitle, String company,
        String country, String timezone, String language, String address, String city, String postcode,
        LocalDate dateOfBirth, Map<String, String> custom, UUID avatarId) {
}
