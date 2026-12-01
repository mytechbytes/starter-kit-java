package com.mytechbytes.starterkit.notifications.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs in the worker, which sends queued messages. The server answering requests has none. */
@Component
@ConditionalOnBooleanProperty("starterkit.worker")
class DeliveryWorker {

    private final Dispatcher dispatcher;
    private final WorkerBeat beat;

    DeliveryWorker(Dispatcher dispatcher, WorkerBeat beat) {
        this.dispatcher = dispatcher;
        this.beat = beat;
    }

    /** More often than the mark lasts, so that the dashboard knows a worker runs. */
    @Scheduled(fixedDelay = 15_000)
    void alive() {
        beat.beat();
    }

    @Scheduled(fixedDelay = 1000)
    void send() {
        while (dispatcher.deliverDue() > 0) {
            // until nothing is due
        }
    }
}
