package com.mytechbytes.starterkit.billing.service;

import java.util.concurrent.TimeUnit;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs in the worker: the billing run as it starts and every quarter of an hour, and online payments between. */
@Component
@ConditionalOnBooleanProperty("starterkit.worker")
class BillingWorker {

    private final BillingRun billing;

    private final OnlinePayments online;

    BillingWorker(BillingRun billing, OnlinePayments online) {
        this.billing = billing;
        this.online = online;
    }

    /** What online payments need with time, every minute, whether or not billing is switched on. */
    @Scheduled(initialDelay = 1, fixedDelay = 1, timeUnit = TimeUnit.MINUTES)
    void payments() {
        online.reconcile();
    }

    @Scheduled(initialDelay = 0, fixedDelay = 15, timeUnit = TimeUnit.MINUTES)
    void run() {
        billing.run();
    }
}
