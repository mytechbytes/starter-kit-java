package com.mytechbytes.starterkit.rbac.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs in the worker. */
@Component
@ConditionalOnBooleanProperty("starterkit.worker")
class RoleNewsWorker {

    private final RoleNews news;

    RoleNewsWorker(RoleNews news) {
        this.news = news;
    }

    @Scheduled(fixedDelay = 5000)
    void send() {
        news.send();
    }
}
