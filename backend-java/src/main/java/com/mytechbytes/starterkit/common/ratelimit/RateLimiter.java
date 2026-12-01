package com.mytechbytes.starterkit.common.ratelimit;

import java.time.Duration;
import java.util.List;

import com.mytechbytes.starterkit.common.error.ApiException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * Counts how often something is tried, across every instance of the server. When Redis cannot be asked the failure
 * reaches the caller, who is refused: a limit that vanishes under load is no limit.
 */
@Component
public class RateLimiter {

    // Counts one try and gives the count and the milliseconds until it starts again. In one step, so that a count can
    // never be left without an end.
    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> HIT = new DefaultRedisScript<>("""
            local n = redis.call('INCR', KEYS[1])
            if n == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[1]) end
            return {n, redis.call('PTTL', KEYS[1])}""", List.class);

    private final StringRedisTemplate redis;

    RateLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** Counts a try by {@code subject}, and refuses it where the limit's tries are used up. */
    public void hit(RateLimit limit, String subject) {
        var wait = count(limit, subject);
        if (wait != null) {
            throw ApiException.tooMany(wait);
        }
    }

    /** Counts a try and says whether it is within the limit, refusing nothing itself. */
    public boolean tryHit(RateLimit limit, String subject) {
        return count(limit, subject) == null;
    }

    /** Whether the limit's tries are used up, counting nothing. */
    public boolean reached(RateLimit limit, String subject) {
        var count = redis.opsForValue().get(key(limit, subject));
        return count != null && Long.parseLong(count) >= limit.max();
    }

    /** Forgets the tries, such as after a success. */
    public void reset(RateLimit limit, String subject) {
        redis.delete(key(limit, subject));
    }

    private static String key(RateLimit limit, String subject) {
        return "limit:" + limit.name() + ":" + subject;
    }

    /** null within the limit; otherwise how long to wait. */
    private Duration count(RateLimit limit, String subject) {
        var result = redis.execute(HIT, List.of(key(limit, subject)), String.valueOf(limit.window().toMillis()));
        if (result == null || result.size() != 2) {
            throw new IllegalStateException("rate limit " + limit.name() + ": no answer from the cache");
        }
        return (Long) result.get(0) > limit.max() ? Duration.ofMillis((Long) result.get(1)) : null;
    }
}
