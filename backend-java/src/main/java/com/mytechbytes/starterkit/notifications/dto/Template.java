package com.mytechbytes.starterkit.notifications.dto;

import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A message's wording on one channel, in one language. subject and body are the wording in use; changed says an
 * administrator wrote it; required are the placeholders the body cannot leave out.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record Template(String language, String event, String channel, String category, String name, String subject,
        String body, boolean changed, Instant updatedAt, Wording builtIn, List<Variable> variables,
        List<String> required) {

    public record Wording(String subject, String body) {
    }

    public record Variable(String name, String example) {
    }
}
