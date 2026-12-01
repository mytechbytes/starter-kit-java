package com.mytechbytes.starterkit.common.changes;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.function.Supplier;

/**
 * Something read from the database and believed for a short while, so that a change made on another instance arrives
 * even where its notice does not.
 */
public final class Held<T> {

    private record Read<T>(T value, Instant until) {
    }

    private static final Duration KEEP = Duration.ofSeconds(15);

    private final Supplier<T> source;
    private final Clock clock;
    private volatile Read<T> held;

    public Held(Supplier<T> source, Clock clock) {
        this.source = source;
        this.clock = clock;
    }

    public T get() {
        var now = clock.instant();
        var read = held;
        if (read == null || !now.isBefore(read.until())) {
            read = new Read<>(source.get(), now.plus(KEEP));
            held = read;
        }
        return read.value();
    }

    /** Makes the next use read again. */
    public void forget() {
        held = null;
    }
}
