package com.mytechbytes.starterkit.users.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/** A further profile field the installation asks for. type is "text", "number", "date" or "select". */
public record ProfileField(String key, String label, String type,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> options, boolean required) {
}
