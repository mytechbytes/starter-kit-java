package com.mytechbytes.starterkit.common.retention;

import java.time.Instant;
import java.util.Map;
import java.util.function.IntSupplier;

/** A module's records that are of no further use after a while. How long each kind is kept is the module's to say. */
public interface Prunable {

    /** Each kind of record, by name, with what removes those kept long enough and says how many went. */
    Map<String, IntSupplier> expired(Instant now);
}
