package com.mytechbytes.starterkit.integrations.apikeys.controller;

import com.mytechbytes.starterkit.integrations.IntegrationsModule;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.integrations.apikeys.dto.ApiKeyViews;
import com.mytechbytes.starterkit.integrations.apikeys.service.ApiKeys;
import com.mytechbytes.starterkit.auth.service.Confirmation;
import com.mytechbytes.starterkit.common.access.RequiresTeamPermission;
import com.mytechbytes.starterkit.features.service.FeatureFlags;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** A team's API keys. The addresses close while integrations are switched off. */
@RestController
@RequestMapping("/api/v1/teams/{teamId}/api-keys")
class ApiKeyController {

    private static final String READ = "team:integrations.key.read";

    private final ApiKeys keys;
    private final Confirmation confirmation;
    private final FeatureFlags features;

    ApiKeyController(ApiKeys keys, Confirmation confirmation, FeatureFlags features) {
        this.keys = keys;
        this.confirmation = confirmation;
        this.features = features;
    }

    private void on() {
        features.require(IntegrationsModule.FLAG);
    }

    @RequiresTeamPermission(READ)
    @GetMapping
    ApiKeyViews.Keys list(@PathVariable UUID teamId) {
        on();
        return keys.list(teamId);
    }

    @RequiresTeamPermission("team:integrations.key.update")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, String> create(@PathVariable UUID teamId, @RequestBody ApiKeyViews.New in) {
        on();
        // A key works for as long as it was made to, whoever is at the keyboard afterwards.
        confirmation.require(in.currentPassword());
        return Map.of("secret", keys.create(teamId, in));
    }

    // Asked again by the service, which allows it while the team is archived too.
    @RequiresTeamPermission(READ)
    @DeleteMapping("/{keyId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revoke(@PathVariable UUID teamId, @PathVariable UUID keyId) {
        on();
        keys.revoke(teamId, keyId);
    }
}
