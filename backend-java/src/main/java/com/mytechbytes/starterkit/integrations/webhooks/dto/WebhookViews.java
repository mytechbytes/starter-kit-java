package com.mytechbytes.starterkit.integrations.webhooks.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

public final class WebhookViews {

    private WebhookViews() {
    }

    /** stopped means whoever last set it up no longer could: saving it again puts that right. */
    public record Hook(UUID id, String url, String description, List<String> events, boolean enabled, boolean stopped,
            String keptBy, Instant createdAt, Instant updatedAt) {
    }

    /** events are those the one asking could choose. */
    public record Hooks(List<Hook> items, List<String> events) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Delivery(UUID id, String event, String status, int attempts, Integer responseStatus,
            String lastError, Map<String, Object> payload, Instant createdAt, Instant sentAt, Instant nextAttemptAt) {
    }

    /** A webhook as someone wants it. What is left out stays. */
    public record Draft(String url, String description, List<String> events, Boolean enabled,
            String currentPassword) {
    }
}
