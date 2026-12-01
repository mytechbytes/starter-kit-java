package com.mytechbytes.starterkit.auth.service;

import java.time.Duration;
import java.util.HexFormat;
import java.util.List;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/** Keeps the code waiting for each number, hashed. */
@Component
public class CodeStore {

    public enum Check {
        /** None waiting: never sent, used or out of date. */
        MISSING,
        RIGHT,
        WRONG,
        /** Wrong, and that was the last try. */
        SPENT
    }

    public record Tried(Check check, long remaining) {
    }

    private static final RedisScript<Long> PUT = new DefaultRedisScript<>("""
            redis.call('DEL', KEYS[1])
            redis.call('HSET', KEYS[1], 'hash', ARGV[1], 'tries', 0)
            redis.call('PEXPIRE', KEYS[1], ARGV[2])
            return 1""", Long.class);

    // One step, so that tries made at once are each counted and a right code is accepted once.
    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> CHECK = new DefaultRedisScript<>("""
            local stored = redis.call('HGET', KEYS[1], 'hash')
            if not stored then return {0, 0} end
            if stored == ARGV[1] then
              redis.call('DEL', KEYS[1])
              return {1, 0}
            end
            local left = tonumber(ARGV[2]) - redis.call('HINCRBY', KEYS[1], 'tries', 1)
            if left <= 0 then
              redis.call('DEL', KEYS[1])
              return {3, 0}
            end
            return {2, left}""", List.class);

    private final StringRedisTemplate redis;

    CodeStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** Replaces any code waiting under the key. */
    public void put(String key, byte[] hash, Duration lifetime) {
        redis.execute(PUT, List.of("otp:" + key), HexFormat.of().formatHex(hash), String.valueOf(lifetime.toMillis()));
    }

    /** Tries a code. A right one is removed, as is one tried too often. */
    public Tried check(String key, byte[] hash, int most) {
        var result = redis.execute(CHECK, List.of("otp:" + key), HexFormat.of().formatHex(hash), String.valueOf(most));
        return new Tried(Check.values()[((Long) result.get(0)).intValue()], (Long) result.get(1));
    }
}
