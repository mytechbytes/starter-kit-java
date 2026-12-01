package com.mytechbytes.starterkit.integrations.webhooks.service;

import com.mytechbytes.starterkit.integrations.IntegrationsModule;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;

import com.mytechbytes.starterkit.common.crypto.SecretBox;
import com.mytechbytes.starterkit.features.service.FeatureFlags;
import com.mytechbytes.starterkit.integration.outbound.OutboundGuard;
import com.mytechbytes.starterkit.integrations.webhooks.entity.WebhookDelivery;
import com.mytechbytes.starterkit.integrations.webhooks.repository.WebhookDeliveryRepository;
import com.mytechbytes.starterkit.integrations.webhooks.repository.WebhookRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Sends what is waiting. The worker does it. A receiver's failure is recorded for another try. */
@Service
public class WebhookSender {

    private static final Logger LOG = LoggerFactory.getLogger(WebhookSender.class);
    /** The wait following each failed attempt; after the last the delivery is given up. */
    private static final List<Duration> RETRY_AFTER = List.of(Duration.ofSeconds(30), Duration.ofMinutes(2),
            Duration.ofMinutes(10), Duration.ofHours(1), Duration.ofHours(6));
    /** How long a delivery taken up is left to whoever took it, should it never report back. */
    private static final Duration LEASE = Duration.ofMinutes(2);
    private static final int AT_A_TIME = 40;

    private final WebhookRepository hooks;
    private final WebhookDeliveryRepository deliveries;
    private final Webhooks rules;
    private final FeatureFlags features;
    private final OutboundGuard guard;
    private final SecretBox box;
    private final MeterRegistry meters;
    private final TransactionTemplate transaction;
    private final Clock clock;

    WebhookSender(WebhookRepository hooks, WebhookDeliveryRepository deliveries, Webhooks rules, FeatureFlags features,
            WebhookGuard guard, SecretBox box, MeterRegistry meters, TransactionTemplate transaction, Clock clock) {
        this.hooks = hooks;
        this.deliveries = deliveries;
        this.rules = rules;
        this.features = features;
        this.guard = guard.guard();
        this.box = box;
        this.meters = meters;
        this.transaction = transaction;
        this.clock = clock;
    }

    /** Sends what is due, several at once, and says how many were taken up. */
    public int sendDue() {
        var due = transaction.execute(status -> {
            var found = deliveries.due(clock.instant(), AT_A_TIME);
            found.forEach(delivery -> delivery.claim(clock.instant().plus(LEASE)));
            return found.stream().map(WebhookDelivery::id).toList();
        });
        try (var together = Executors.newFixedThreadPool(8, Thread.ofVirtual().factory())) {
            due.forEach(id -> together.execute(() -> {
                try {
                    deliver(id);
                } catch (RuntimeException e) {
                    LOG.error("a webhook delivery failed: {} {}", id, e.getClass().getSimpleName());
                }
            }));
        }
        return due.size();
    }

    private record Outgoing(String url, String event, byte[] body, String secret, int attempts) {
    }

    /** What to send, or why nothing is sent. */
    private record Prepared(Outgoing outgoing, String skipped) {
    }

    private Prepared prepare(UUID id) {
        var delivery = deliveries.findById(id).orElseThrow();
        var hook = hooks.find(delivery.webhookId()).orElse(null);
        if (hook == null) {
            return new Prepared(null, "the team is gone");
        }
        if (!features.enabled(IntegrationsModule.FLAG)) {
            return new Prepared(null, "integrations are switched off");
        }
        if (!hook.enabled()) {
            return new Prepared(null, "the webhook is switched off");
        }
        // Asked now, not when the event happened: someone who has since lost the right sends nothing more.
        var needed = delivery.event().equals(WebhookEvents.PING) ? List.of(hook.events())
                : List.of(delivery.event());
        if (!rules.allows(hook.teamId(), hook.keptBy(), needed)) {
            return new Prepared(null, "whoever set the webhook up can no longer do so");
        }
        var secret = new String(box.open(hook.secret(), Webhooks.context(hook.id())), StandardCharsets.UTF_8);
        return new Prepared(new Outgoing(hook.url(), delivery.event(),
                delivery.payload().getBytes(StandardCharsets.UTF_8), secret, delivery.attempts()), null);
    }

    private void finish(UUID id, String outcome, Integer status, String problem) {
        transaction.executeWithoutResult(t -> deliveries.findById(id)
                .ifPresent(d -> d.finish(outcome, status, problem, clock.instant())));
    }

    private void count(String outcome) {
        meters.counter("starterkit.messages", "channel", "webhook", "result", outcome).increment();
    }

    private void deliver(UUID id) {
        var prepared = transaction.execute(status -> prepare(id));
        if (prepared.outgoing() == null) {
            count("skipped");
            finish(id, "skipped", null, prepared.skipped());
            return;
        }
        var out = prepared.outgoing();
        Integer status = null;
        // What went wrong is said without the address, which may hold a password.
        String problem = null;
        try {
            var uri = guard.check(out.url());
            var headers = new LinkedHashMap<String, String>();
            headers.put("Content-Type", "application/json");
            headers.put("User-Agent", "StarterKit-Webhooks/1");
            headers.put("Webhook-Event", out.event());
            headers.put("Webhook-Delivery", id.toString());
            headers.put(Signature.HEADER, Signature.of(out.secret(), clock.instant(), out.body()));
            // What a receiver says is not kept: only that it was heard.
            status = guard.post(uri, headers, out.body());
            if (status < 200 || status > 299) {
                problem = "answered " + status;
            }
        } catch (OutboundGuard.Refused e) {
            problem = "the address leads into a private network";
        } catch (java.net.SocketTimeoutException e) {
            problem = "no answer in time";
        } catch (IOException e) {
            problem = "could not connect";
        }
        if (problem == null) {
            count("sent");
            finish(id, "sent", status, null);
        } else if (out.attempts() > RETRY_AFTER.size()) {
            // The receiver's fault, not this application's: worth a warning, not an alarm.
            LOG.warn("webhook delivery given up: {}: {}", id, problem);
            count("failed");
            finish(id, "failed", status, problem);
        } else {
            count("retry");
            var at = clock.instant().plus(RETRY_AFTER.get(Math.max(out.attempts(), 1) - 1));
            var answered = status;
            var why = problem;
            transaction.executeWithoutResult(t -> deliveries.findById(id)
                    .ifPresent(d -> d.retry(at, answered, why)));
        }
    }
}
