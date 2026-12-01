package com.mytechbytes.starterkit.auth.service;

import java.time.Duration;
import java.util.HexFormat;
import java.util.Optional;

import com.mytechbytes.starterkit.common.crypto.Tokens;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Keeps, briefly, what is waiting to be completed. Each is found by a random token held in a cookie. */
@Component
public class PendingStore {

    private final StringRedisTemplate redis;
    private final JsonMapper json;

    PendingStore(StringRedisTemplate redis, JsonMapper json) {
        this.redis = redis;
        this.json = json;
    }

    private static String key(String kind, String token) {
        return "pending:" + kind + ":" + HexFormat.of().formatHex(Tokens.hash(token));
    }

    public String put(String kind, Object value, Duration lifetime) {
        var token = Tokens.next();
        redis.opsForValue().set(key(kind, token), json.writeValueAsString(value), lifetime);
        return token;
    }

    public <T> Optional<T> get(String kind, String token, Class<T> type) {
        if (token == null || token.isEmpty()) {
            return Optional.empty();
        }
        return Optional.ofNullable(redis.opsForValue().get(key(kind, token))).map(text -> json.readValue(text, type));
    }

    /** {@link #get} that also removes, in one step: only one caller gets it. */
    public <T> Optional<T> take(String kind, String token, Class<T> type) {
        if (token == null || token.isEmpty()) {
            return Optional.empty();
        }
        return Optional.ofNullable(redis.opsForValue().getAndDelete(key(kind, token)))
                .map(text -> json.readValue(text, type));
    }
}
