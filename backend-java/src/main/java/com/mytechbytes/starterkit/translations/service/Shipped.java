package com.mytechbytes.starterkit.translations.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import com.mytechbytes.starterkit.common.text.ShippedFiles;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The wording that comes with the program: one file for each platform and language in resources/i18n, named such as
 * web.hi.json, mapping a key to its text. For the web screens and the server's messages the key is the English text
 * itself, so there is no English file.
 */
@Component
class Shipped {

    private final Map<String, Map<String, Map<String, String>>> files = new HashMap<>();

    Shipped(JsonMapper json) {
        for (var resource : ShippedFiles.of("*.json")) {
            var parts = resource.getFilename().split("\\.");
            try (var in = resource.getInputStream()) {
                Map<String, String> messages = json.readValue(in,
                        new TypeReference<LinkedHashMap<String, String>>() { });
                files.computeIfAbsent(parts[0], p -> new HashMap<>())
                        .computeIfAbsent(parts[1], l -> new HashMap<>()).putAll(messages);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    Map<String, String> of(String platform, String language) {
        return files.getOrDefault(platform, Map.of()).getOrDefault(language, Map.of());
    }

    /** The keys a platform's program asks for: those of any of its files. */
    Set<String> keys(String platform) {
        var keys = new HashSet<String>();
        files.getOrDefault(platform, Map.of()).values().forEach(messages -> keys.addAll(messages.keySet()));
        return keys;
    }
}
