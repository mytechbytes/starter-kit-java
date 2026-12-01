package com.mytechbytes.starterkit.health.service;

/** One thing the application depends on. Every bean of this kind is asked by {@code /readyz}. */
public interface HealthCheck {

    /** The name in the answer. */
    String name();

    /** Throws when the thing cannot be used. */
    void check() throws Exception;
}
