package com.mytechbytes.starterkit.common.retention;

import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs in the worker: a minute after it starts, and every hour. Several workers doing it at once do no harm. */
@Component
@ConditionalOnBooleanProperty("starterkit.worker")
class RetentionWorker {

    private static final Logger LOG = LoggerFactory.getLogger(RetentionWorker.class);

    private final Retention retention;

    RetentionWorker(Retention retention) {
        this.retention = retention;
    }

    @Scheduled(initialDelay = 1, fixedDelay = 60, timeUnit = TimeUnit.MINUTES)
    void prune() {
        var removed = retention.prune();
        if (removed.values().stream().anyMatch(n -> n > 0)) {
            LOG.info("old records removed: {}", removed);
        }
    }
}
