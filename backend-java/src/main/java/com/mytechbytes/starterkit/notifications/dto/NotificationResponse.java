package com.mytechbytes.starterkit.notifications.dto;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

/** A notification as its owner sees it. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record NotificationResponse(UUID id, String category, String event, String title, String body, String link,
        UUID teamId, boolean read, boolean archived, Instant createdAt) {
}
