package com.mytechbytes.starterkit.announcements.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

public final class AnnouncementViews {

    private AnnouncementViews() {
    }

    /** An announcement in one language. */
    public record Words(String title, String body) {
    }

    /** What a reader is shown. */
    public record Shown(UUID id, String level, Instant startsAt, Map<String, Words> texts) {
    }

    /** What those who write them see. roleId is the platform role it is for; empty for everyone. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Written(UUID id, String level, Instant startsAt, Map<String, Words> texts, UUID roleId,
            String roleName, Instant endsAt, String createdBy, Instant updatedAt) {
    }

    /** An announcement as someone wants it. Without a start it begins at once; without an end it stays. */
    public record Draft(String level, UUID roleId, Instant startsAt, Instant endsAt, Map<String, Words> texts) {
    }
}
