package com.mytechbytes.starterkit.integrations;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.mytechbytes.starterkit.audit.service.RecordedActions;
import com.mytechbytes.starterkit.common.modules.InstalledModule;
import org.springframework.stereotype.Component;

/** API keys and webhooks: what programs call the API with, and how other systems are told what happens in a team. */
@Component
public class IntegrationsModule implements InstalledModule, RecordedActions {

    /** The feature that switches both on and off. */
    public static final String FLAG = "integrations";

    @Override
    public String name() {
        return "integrations";
    }

    @Override
    public Optional<String> permissionGroup() {
        return Optional.of("Integrations");
    }

    @Override
    public List<Feature> features() {
        return List.of(new Feature(FLAG, "API keys and webhooks",
                "Programs calling the API with a team's key, and messages to other systems. While off, keys are "
                        + "refused and nothing is sent."));
    }

    @Override
    public Map<String, String> said() {
        return Map.of("integration.key_created", "created an API key",
                "integration.key_revoked", "revoked an API key",
                "integration.webhook_added", "added a webhook",
                "integration.webhook_changed", "changed a webhook",
                "integration.webhook_secret_replaced", "replaced a webhook\u2019s secret",
                "integration.webhook_removed", "removed a webhook");
    }
}
