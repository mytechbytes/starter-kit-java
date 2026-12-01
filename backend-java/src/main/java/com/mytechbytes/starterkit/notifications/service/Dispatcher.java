package com.mytechbytes.starterkit.notifications.service;

import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.common.crypto.SecretBox;
import com.mytechbytes.starterkit.integration.mail.MailMessage;
import com.mytechbytes.starterkit.integration.mail.MailTransport;
import com.mytechbytes.starterkit.integration.push.PushSender;
import com.mytechbytes.starterkit.integration.push.Subscription;
import com.mytechbytes.starterkit.integration.sms.TextTransport;
import com.mytechbytes.starterkit.notifications.entity.Delivery;
import com.mytechbytes.starterkit.notifications.repository.DeliveryRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Sends the messages that are due. A failure to send is recorded for another try. */
@Service
public class Dispatcher {

    private static final Logger LOG = LoggerFactory.getLogger(Dispatcher.class);
    /** The wait following each failed attempt; after the last the message is given up. */
    private static final List<Duration> RETRY_AFTER = List.of(Duration.ofSeconds(30), Duration.ofMinutes(2),
            Duration.ofMinutes(10), Duration.ofMinutes(30));
    private static final Duration CLAIMED_FOR = Duration.ofMinutes(2);
    private static final int AT_ONCE = 20;
    /** How long a push service holds a message for a browser that is not running. */
    private static final Duration PUSH_KEPT = Duration.ofHours(24);
    /** Keeps a notification within what a push service carries, in any script. A screen shows far less. */
    private static final int PUSHED_BODY = 500;

    private record Claimed(UUID id, String channel, String destination, String event, byte[] content, int attempts,
            boolean expired, UUID notification) {
    }

    private final DeliveryRepository deliveries;
    private final TransactionTemplate transaction;
    private final MailTransport mail;
    private final TextTransport texts;
    private final PushSender browsers;
    private final PushDevices devices;
    private final SecretBox box;
    private final JsonMapper json;
    private final MeterRegistry meters;
    private final Clock clock;

    Dispatcher(DeliveryRepository deliveries, TransactionTemplate transaction, MailTransport mail, TextTransport texts,
            PushSender browsers, PushDevices devices, SecretBox box, JsonMapper json, MeterRegistry meters,
            Clock clock) {
        this.browsers = browsers;
        this.devices = devices;
        this.deliveries = deliveries;
        this.transaction = transaction;
        this.mail = mail;
        this.texts = texts;
        this.box = box;
        this.json = json;
        this.meters = meters;
        this.clock = clock;
    }

    /** Sends what is due now, and says how many messages were taken. */
    public int deliverDue() {
        var claimed = transaction.execute(status -> {
            var now = clock.instant();
            return deliveries.due(now, AT_ONCE).stream().map(delivery -> {
                var expired = delivery.expiresAt() != null && !now.isBefore(delivery.expiresAt());
                delivery.claim(now.plus(CLAIMED_FOR));
                return new Claimed(delivery.id(), delivery.channel(), delivery.destination(), delivery.eventType(),
                        delivery.content(), delivery.attempts(), expired,
                        delivery.notificationId());
            }).toList();
        });
        claimed.forEach(this::deliver);
        return claimed.size();
    }

    private void deliver(Claimed message) {
        var log = LOG.atInfo().addKeyValue("delivery_id", message.id()).addKeyValue("event", message.event())
                .addKeyValue("attempt", message.attempts());
        if (message.expired()) {
            finish(message, "skipped", "expired");
            return;
        }
        try {
            var content = json.readTree(box.open(message.content(), Notifier.context(message.id())));
            var text = content.path("text").asString();
            switch (message.channel()) {
                case "email" -> mail.send(
                        new MailMessage(message.destination(), content.path("subject").asString(), text));
                case "sms" -> texts.send(message.destination(), text);
                default -> push(message, content);
            }
        } catch (PushSender.Gone e) {
            // The browser is gone, or was never one: trying again changes nothing.
            finish(message, "skipped", "the browser no longer takes notifications");
            return;
        } catch (PushSender.Unusable e) {
            LOG.warn("message {} not sent: {}", message.id(), e.getMessage());
            finish(message, "failed", e.getMessage());
            return;
        } catch (Exception e) {
            var why = e.getClass().getSimpleName() + ": " + e.getMessage();
            if (message.attempts() > RETRY_AFTER.size()) {
                LOG.error("message {} given up: {}", message.id(), why);
                finish(message, "failed", why);
                return;
            }
            LOG.warn("message {} not sent, will try again: {}", message.id(), why);
            change(message.id(), delivery -> delivery.retry(
                    clock.instant().plus(RETRY_AFTER.get(Math.max(message.attempts(), 1) - 1)), why));
            count(message.channel(), "retry");
            return;
        }
        log.log("message sent");
        finish(message, "sent", null);
    }

    private void push(Claimed message, JsonNode content) throws Exception {
        var to = json.treeToValue(content.path("to"), Subscription.class);
        var shown = new LinkedHashMap<String, Object>();
        // The same for a notification sent again, so that it shows once.
        if (message.notification() != null) {
            shown.put("id", message.notification().toString());
        }
        shown.put("title", content.path("subject").asString());
        var body = content.path("text").asString();
        shown.put("body", body.codePointCount(0, body.length()) <= PUSHED_BODY ? body
                : body.substring(0, body.offsetByCodePoints(0, PUSHED_BODY - 1)) + "\u2026");
        var link = content.path("link").asString("");
        if (!link.isEmpty()) {
            shown.put("link", link);
        }
        try {
            browsers.send(to, json.writeValueAsBytes(shown), PUSH_KEPT);
        } catch (PushSender.Gone e) {
            transaction.executeWithoutResult(status -> devices.gone(to.endpoint()));
            throw e;
        }
    }

    private void finish(Claimed message, String outcome, String why) {
        change(message.id(), delivery -> delivery.finish(outcome, why, clock.instant()));
        count(message.channel(), outcome);
    }

    private void change(UUID id, java.util.function.Consumer<Delivery> what) {
        transaction.executeWithoutResult(status -> deliveries.findById(id).ifPresent(what));
    }

    private void count(String channel, String outcome) {
        meters.counter("starterkit.messages", "channel", channel, "result", outcome).increment();
    }
}
