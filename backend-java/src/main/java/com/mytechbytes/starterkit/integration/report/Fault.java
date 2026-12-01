package com.mytechbytes.starterkit.integration.report;

/**
 * One thing that failed. It says what went wrong and where, never who: no account, address or caller is part of it.
 * {@code route} is the pattern of the address or page, never the address itself.
 */
public record Fault(Source source, String kind, String message, String stack, String route, String requestId) {

    public enum Source { SERVER, WORKER, BROWSER }

    private static final int MAX_KIND = 200;
    private static final int MAX_MESSAGE = 2000;
    private static final int MAX_STACK = 8000;

    /** The fault fit to leave the application: scrubbed of what looks like an address, a number or a secret, and cut. */
    public Fault cleaned() {
        return new Fault(source, clean(kind, MAX_KIND), clean(message, MAX_MESSAGE), clean(stack, MAX_STACK),
                clean(route, MAX_KIND), requestId);
    }

    private static String clean(String text, int most) {
        var scrubbed = Scrubber.scrub(text == null ? "" : text);
        if (scrubbed.length() <= most) {
            return scrubbed;
        }
        // Not in the middle of a character made of two.
        var end = Character.isHighSurrogate(scrubbed.charAt(most - 1)) ? most - 1 : most;
        return scrubbed.substring(0, end) + "…";
    }
}
