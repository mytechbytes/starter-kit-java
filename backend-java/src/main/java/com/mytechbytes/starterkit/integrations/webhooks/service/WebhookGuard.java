package com.mytechbytes.starterkit.integrations.webhooks.service;

import com.mytechbytes.starterkit.config.Settings;
import com.mytechbytes.starterkit.integration.outbound.OutboundGuard;
import org.springframework.stereotype.Component;

/** Where webhooks may lead: the public internet, unless a developer's machine is allowed. */
@Component
class WebhookGuard {

    private final OutboundGuard guard;

    WebhookGuard(Settings settings) {
        this.guard = new OutboundGuard(settings.webhooksAllowPrivate());
    }

    OutboundGuard guard() {
        return guard;
    }
}
