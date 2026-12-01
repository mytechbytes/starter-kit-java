package com.mytechbytes.starterkit.security.service;

/**
 * A readable description of where a session runs, from what the browser says of itself. It is for people to recognise
 * their own devices, not for any decision.
 */
public record Device(String browser, String os, String kind) {

    /** The order matters: most browsers also name the ones they descend from. */
    public static Device describe(String agent) {
        var text = agent == null ? "" : agent;
        var browser = "";
        if (has(text, "Edg/", "EdgA/", "EdgiOS/")) {
            browser = "Edge";
        } else if (has(text, "OPR/")) {
            browser = "Opera";
        } else if (has(text, "SamsungBrowser/")) {
            browser = "Samsung Internet";
        } else if (has(text, "Firefox/", "FxiOS/")) {
            browser = "Firefox";
        } else if (has(text, "Chrome/", "CriOS/")) {
            browser = "Chrome";
        } else if (has(text, "Safari/") && has(text, "Version/")) {
            browser = "Safari";
        }
        if (has(text, "iPad")) {
            return new Device(browser, "iPadOS", "Tablet");
        } else if (has(text, "iPhone")) {
            return new Device(browser, "iOS", "Mobile");
        } else if (has(text, "Android")) {
            return new Device(browser, "Android", has(text, "Mobile") ? "Mobile" : "Tablet");
        } else if (has(text, "Windows")) {
            return new Device(browser, "Windows", "Desktop");
        } else if (has(text, "Mac OS X")) {
            return new Device(browser, "macOS", "Desktop");
        } else if (has(text, "CrOS")) {
            return new Device(browser, "ChromeOS", "Desktop");
        } else if (has(text, "Linux")) {
            return new Device(browser, "Linux", "Desktop");
        }
        return new Device(browser, "", "");
    }

    private static boolean has(String text, String... parts) {
        for (var part : parts) {
            if (text.contains(part)) {
                return true;
            }
        }
        return false;
    }

    /** What a device is, for a sentence: "Chrome on macOS". */
    public String label() {
        if (!browser.isEmpty() && !os.isEmpty()) {
            return browser + " on " + os;
        }
        if (!browser.isEmpty()) {
            return browser;
        }
        return os.isEmpty() ? "an unrecognised device" : "a " + os + " device";
    }
}
