package com.mytechbytes.starterkit.notifications.service;

import java.time.Duration;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** The worker says that it is running by renewing a mark in Redis, which fades if it stops. */
@Component
public class WorkerBeat {

    private static final String MARK = "starterkit:worker:alive";
    private static final Duration LASTS = Duration.ofMinutes(1);

    /** Whether a worker has been heard from lately. */
    public enum Heard { HEARD, SILENT, UNKNOWN }

    private final StringRedisTemplate redis;

    WorkerBeat(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public void beat() {
        redis.opsForValue().set(MARK, "1", LASTS);
    }

    public Heard heard() {
        try {
            return redis.hasKey(MARK) ? Heard.HEARD : Heard.SILENT;
        } catch (RuntimeException e) {
            return Heard.UNKNOWN;
        }
    }
}
