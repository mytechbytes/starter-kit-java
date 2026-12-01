package com.mytechbytes.starterkit.security.service;

import java.time.Duration;
import java.util.UUID;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Remembers, quickly, which sessions have ended while their access tokens are still in date. */
@Component
public class Revocations {

    private final StringRedisTemplate redis;

    Revocations(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /**
     * Marks a session as ended at once, so that nothing is let through if this cannot be done. Where the change that
     * ended it is undone, so is the mark.
     */
    public void mark(UUID sessionId, Duration keep) {
        var key = "session:ended:" + sessionId;
        redis.opsForValue().set(key, "1", keep);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_ROLLED_BACK) {
                        redis.delete(key);
                    }
                }
            });
        }
    }

    public boolean revoked(UUID sessionId) {
        return Boolean.TRUE.equals(redis.hasKey("session:ended:" + sessionId));
    }

    /** True once in each period for a session, to pace the writing of activity. */
    public boolean firstSight(UUID sessionId, Duration period) {
        return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent("session:seen:" + sessionId, "1", period));
    }
}
