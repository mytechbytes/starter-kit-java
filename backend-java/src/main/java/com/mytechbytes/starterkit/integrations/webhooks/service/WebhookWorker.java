package com.mytechbytes.starterkit.integrations.webhooks.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs in the worker. */
@Component
@ConditionalOnBooleanProperty("starterkit.worker")
class WebhookWorker {

    private final WebhookSender sender;

    WebhookWorker(WebhookSender sender) {
        this.sender = sender;
    }

    @Scheduled(fixedDelay = 1000)
    void send() {
        while (sender.sendDue() > 0) {
            // until nothing is due
        }
    }
}
