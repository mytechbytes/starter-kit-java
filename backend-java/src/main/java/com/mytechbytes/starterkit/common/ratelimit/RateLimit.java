package com.mytechbytes.starterkit.common.ratelimit;

import java.time.Duration;

/** Allows {@code max} tries in each {@code window}. */
public record RateLimit(String name, int max, Duration window) {
}
