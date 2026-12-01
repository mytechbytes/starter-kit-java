package com.mytechbytes.starterkit.users.dto;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

/** One's own account with the personal details lists never carry. fields describe the installation's own. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ProfileResponse(UserResponse user, String firstName, String lastName, String company, String timezone,
        String language, String country, String address, String city, String postcode, String dateOfBirth,
        Map<String, String> customFields, List<ProfileField> fields, Completion completion) {
}
