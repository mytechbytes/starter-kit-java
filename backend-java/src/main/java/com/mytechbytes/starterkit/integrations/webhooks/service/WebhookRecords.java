package com.mytechbytes.starterkit.integrations.webhooks.service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntSupplier;

import com.mytechbytes.starterkit.common.crypto.Reencryption;
import com.mytechbytes.starterkit.common.crypto.Rekeying;
import com.mytechbytes.starterkit.common.retention.Prunable;
import com.mytechbytes.starterkit.integrations.webhooks.repository.WebhookDeliveryRepository;
import com.mytechbytes.starterkit.integrations.webhooks.repository.WebhookRepository;
import org.springframework.stereotype.Component;

/** How long the record of deliveries is kept, and the signing secrets when the key changes. */
@Component
class WebhookRecords implements Prunable, Reencryption {

    private static final Duration KEPT = Duration.ofDays(30);

    private final WebhookRepository hooks;
    private final WebhookDeliveryRepository deliveries;
    private final Rekeying rekeying;

    WebhookRecords(WebhookRepository hooks, WebhookDeliveryRepository deliveries, Rekeying rekeying) {
        this.hooks = hooks;
        this.deliveries = deliveries;
        this.rekeying = rekeying;
    }

    @Override
    public Map<String, IntSupplier> expired(Instant now) {
        return Map.of("webhook deliveries", () -> deliveries.removeFinished(now.minus(KEPT)));
    }

    @Override
    public List<Moved> reencrypt() {
        return List.of(rekeying.move("webhook signing secrets",
                after -> hooks.secretsAfter(after).stream().map(row -> new Rekeying.Stored((UUID) row[0],
                        (byte[]) row[1], Webhooks.context((UUID) row[0]))).toList(),
                (stored, next) -> hooks.replaceSecret(stored.id(), stored.value(), next)));
    }
}
