package com.mytechbytes.starterkit.health.service;

import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.stereotype.Component;

@Component
class CacheCheck implements HealthCheck {

    private final RedisConnectionFactory redis;

    CacheCheck(RedisConnectionFactory redis) {
        this.redis = redis;
    }

    @Override
    public String name() {
        return "cache";
    }

    @Override
    public void check() {
        try (var connection = redis.getConnection()) {
            connection.ping();
        }
    }
}
