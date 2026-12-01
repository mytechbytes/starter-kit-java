package com.mytechbytes.starterkit.integration.report;

/**
 * Takes faults to wherever they are watched. One strategy is chosen by the settings. {@code report} returns at once and
 * never fails its caller; it cleans the fault itself, so nothing leaves unscrubbed.
 */
public interface ErrorReporter {

    void report(Fault fault);
}
