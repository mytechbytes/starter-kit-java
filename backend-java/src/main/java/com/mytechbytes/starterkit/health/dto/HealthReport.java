package com.mytechbytes.starterkit.health.dto;

import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

public record HealthReport(String status, @JsonInclude(JsonInclude.Include.NON_NULL) Map<String, String> checks) {

    public static final String OK = "ok";
    public static final String UNAVAILABLE = "unavailable";
}
