package com.mytechbytes.starterkit.translations.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Languages and wording as the screens and a mobile application see them. */
public final class Views {

    private Views() {
    }

    public record Offered(String code, String name, String nativeName) {
    }

    /** byDefault is the language new accounts get. */
    public record OfferedLanguages(List<Offered> languages,
            @com.fasterxml.jackson.annotation.JsonProperty("default") String byDefault) {
    }

    public record Messages(String platform, String language, Map<String, String> messages) {
    }

    /** How much of one platform's wording a language has. */
    public record Progress(String platform, int translated, int total) {
    }

    public record Language(String code, String name, String nativeName, boolean enabled, List<Progress> progress) {
    }

    /**
     * One key as administrators see it. value is what is shown in the language, empty if nothing is, and the English
     * shows instead. state is "shipped", "changed", "added" or "missing".
     */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Row(String key, String english, String value, String shipped, String state, Instant updatedAt) {
    }
}
