package com.mytechbytes.starterkit.common.modules;

import java.util.UUID;

/** A module's sample records, for a place to try things out. Adding them again does nothing twice. */
public interface SampleRecords {

    /** They are recorded as done by the administrator, and hang on the first sample team. */
    void add(UUID administrator, UUID teamId);
}
