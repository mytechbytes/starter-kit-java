package com.mytechbytes.starterkit.search.dto;

import java.util.Map;
import com.fasterxml.jackson.annotation.JsonAnyGetter;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * What a search finds. A person found through a team carries the membership that shows them, and no number.
 * administration says a record is opened in administration, and not as one's own.
 */
public record Found(List<Person> people, List<Team> teams,
        /* What modules let be searched for, each list under its own name. */
        @JsonAnyGetter Map<String, List<?>> more) {

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Person(UUID id, String name, String email, String phone, UUID teamId, UUID memberId,
            String teamName) {
    }

    public record Team(UUID id, String name, String ownerName, boolean personal, boolean archived,
            boolean administration) {
    }

    public static Found nothing() {
        return new Found(List.of(), List.of(), Map.of());
    }
}
