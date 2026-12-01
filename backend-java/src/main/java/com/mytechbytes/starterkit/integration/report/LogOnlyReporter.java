package com.mytechbytes.starterkit.integration.report;

/** Used when no error tracking service is named: what failed is in the logs already, and nowhere else. */
public class LogOnlyReporter implements ErrorReporter {

    @Override
    public void report(Fault fault) {
        // Whoever found the fault has logged it.
    }
}
