package com.mytechbytes.starterkit.integrations.webhooks.controller;

import com.mytechbytes.starterkit.integrations.IntegrationsModule;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.auth.service.Confirmation;
import com.mytechbytes.starterkit.common.access.RequiresTeamPermission;
import com.mytechbytes.starterkit.common.list.ListPage;
import com.mytechbytes.starterkit.common.list.ListQuery;
import com.mytechbytes.starterkit.features.service.FeatureFlags;
import com.mytechbytes.starterkit.integrations.webhooks.dto.WebhookViews;
import com.mytechbytes.starterkit.integrations.webhooks.service.Webhooks;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** A team's webhooks. The addresses close while integrations are switched off. */
@RestController
@RequestMapping("/api/v1/teams/{teamId}/webhooks")
class WebhookController {

    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;
    private static final String READ = "team:integrations.webhook.read";
    private static final String UPDATE = "team:integrations.webhook.update";

    record Proof(String currentPassword) {
    }

    private final Webhooks webhooks;
    private final Confirmation confirmation;
    private final FeatureFlags features;

    WebhookController(Webhooks webhooks, Confirmation confirmation, FeatureFlags features) {
        this.webhooks = webhooks;
        this.confirmation = confirmation;
        this.features = features;
    }

    private void on() {
        features.require(IntegrationsModule.FLAG);
    }

    @RequiresTeamPermission(READ)
    @GetMapping
    WebhookViews.Hooks list(@PathVariable UUID teamId) {
        on();
        return webhooks.list(teamId);
    }

    @RequiresTeamPermission(UPDATE)
    @PostMapping(consumes = JSON)
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, String> create(@PathVariable UUID teamId, @RequestBody WebhookViews.Draft in) {
        on();
        // What a team does is about to be sent somewhere.
        confirmation.require(in.currentPassword());
        return Map.of("secret", webhooks.create(teamId, in));
    }

    @RequiresTeamPermission(UPDATE)
    @PatchMapping(path = "/{webhookId}", consumes = JSON)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void update(@PathVariable UUID teamId, @PathVariable UUID webhookId, @RequestBody WebhookViews.Draft in) {
        on();
        // Anything that changes where or what is sent asks who is there; switching it on or off does not.
        if (in.url() != null || in.events() != null) {
            confirmation.require(in.currentPassword());
        }
        webhooks.update(teamId, webhookId, in);
    }

    @RequiresTeamPermission(UPDATE)
    @DeleteMapping("/{webhookId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID teamId, @PathVariable UUID webhookId) {
        on();
        webhooks.delete(teamId, webhookId);
    }

    @RequiresTeamPermission(UPDATE)
    @PostMapping(path = "/{webhookId}/secret", consumes = JSON)
    Map<String, String> secret(@PathVariable UUID teamId, @PathVariable UUID webhookId, @RequestBody Proof in) {
        on();
        confirmation.require(in.currentPassword());
        return Map.of("secret", webhooks.replaceSecret(teamId, webhookId));
    }

    @RequiresTeamPermission(UPDATE)
    @PostMapping("/{webhookId}/test")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void test(@PathVariable UUID teamId, @PathVariable UUID webhookId) {
        on();
        webhooks.test(teamId, webhookId);
    }

    @RequiresTeamPermission(READ)
    @GetMapping("/{webhookId}/deliveries")
    ListPage<WebhookViews.Delivery> deliveries(@PathVariable UUID teamId, @PathVariable UUID webhookId,
            @RequestParam(required = false) String page, @RequestParam(required = false) String pageSize,
            @RequestParam(required = false) String sort) {
        on();
        return webhooks.deliveries(teamId, webhookId, ListQuery.of(page, pageSize, sort, "-createdAt"));
    }

    @RequiresTeamPermission(UPDATE)
    @PostMapping("/{webhookId}/deliveries/{deliveryId}/redeliver")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void again(@PathVariable UUID teamId, @PathVariable UUID webhookId, @PathVariable UUID deliveryId) {
        on();
        webhooks.again(teamId, webhookId, deliveryId);
    }
}
