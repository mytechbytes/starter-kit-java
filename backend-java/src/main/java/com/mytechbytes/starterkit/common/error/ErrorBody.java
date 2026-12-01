package com.mytechbytes.starterkit.common.error;

import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

/** The one shape of every refusal. */
public record ErrorBody(Detail error) {

    public record Detail(String code, String message,
            @JsonInclude(JsonInclude.Include.NON_NULL) Map<String, String> fields) {
    }
}
