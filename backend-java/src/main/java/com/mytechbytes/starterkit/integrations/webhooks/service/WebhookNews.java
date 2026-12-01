package com.mytechbytes.starterkit.integrations.webhooks.service;

import com.mytechbytes.starterkit.integrations.IntegrationsModule;
import java.util.LinkedHashMap;
import java.util.UUID;

import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditListener;
import com.mytechbytes.starterkit.features.service.FeatureFlags;
import com.mytechbytes.starterkit.integrations.webhooks.repository.WebhookRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Stores a delivery for every webhook that wants what is recorded for a team, with the change it tells of, so that
 * neither happens without the other.
 */
@Component
class WebhookNews implements AuditListener {

    private final WebhookRepository hooks;
    private final FeatureFlags features;
    // Asked for when first needed: webhooks record what is done to them, and so use the recorder that calls here.
    private final ObjectProvider<Webhooks> webhooks;

    private final WebhookEvents known;

    WebhookNews(WebhookRepository hooks, FeatureFlags features, ObjectProvider<Webhooks> webhooks,
            WebhookEvents known) {
        this.known = known;
        this.hooks = hooks;
        this.features = features;
        this.webhooks = webhooks;
    }

    @Override
    public void recorded(UUID id, UUID actorId, AuditEntry entry) {
        if (entry.teamId() == null || known.named(entry.action()).isEmpty()
                || !features.enabled(IntegrationsModule.FLAG)) {
            return;
        }
        var subscribed = hooks.subscribed(entry.teamId(), entry.action());
        if (subscribed.isEmpty()) {
            return;
        }
        var target = new LinkedHashMap<String, Object>();
        target.put("type", entry.targetType());
        target.put("id", entry.targetId());
        var data = new LinkedHashMap<String, Object>();
        data.put("target", target);
        data.put("details", known.passedOn(entry.metadata()));
        var service = webhooks.getObject();
        var payload = service.payload(id, entry.action(), entry.teamId(), actorId, data);
        subscribed.forEach(hook -> service.queue(hook, entry.action(), payload));
    }
}
