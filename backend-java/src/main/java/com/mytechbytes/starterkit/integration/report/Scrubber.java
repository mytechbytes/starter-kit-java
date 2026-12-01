package com.mytechbytes.starterkit.integration.report;

import java.util.List;
import java.util.regex.Pattern;

/** Removes from text what looks like an address, a number or a secret. */
public final class Scrubber {

    private record Rule(Pattern form, String with) {
        Rule(String form, String with) {
            this(Pattern.compile(form), with);
        }
    }

    private static final List<Rule> RULES = List.of(
            // The password in an address such as postgres://user:password@host.
            new Rule("([a-z][a-z0-9+.-]*://[^\\s/:@]+):[^\\s/@]+@", "$1:[secret]@"),
            // What follows "?" or "#" in an address: links carry their tokens there.
            new Rule("((?:https?://|/)[^\\s?#\"']*)[?#][^\\s\"')]+", "$1[query]"),
            new Rule("(?i)\\b(bearer|basic)\\s+[A-Za-z0-9._~+/=-]{6,}", "$1 [secret]"),
            new Rule("(?i)\\b(token|password|secret|code|key|authorization)([\"']?\\s*[:=]\\s*[\"']?)[^\\s\"',;&]+",
                    "$1$2[secret]"),
            new Rule("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}", "[email]"),
            // Signed tokens, and long runs of letters and digits that are keys more often than words.
            new Rule("eyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+", "[token]"),
            new Rule("\\b[A-Za-z0-9_-]{40,}\\b", "[secret]"),
            new Rule("\\+\\d[\\d ]{7,17}\\d", "[number]"));

    private Scrubber() {
    }

    public static String scrub(String text) {
        for (var rule : RULES) {
            text = rule.form().matcher(text).replaceAll(rule.with());
        }
        return text;
    }
}
