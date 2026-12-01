package com.mytechbytes.starterkit.common.list;

/** Words asked for in a list. */
public final class Search {

    private static final int MOST = 100;

    private Search() {
    }

    /** The words as typed, no longer than a search needs to be. */
    public static String of(String query) {
        var words = query == null ? "" : query.strip();
        return words.codePointCount(0, words.length()) <= MOST ? words
                : words.substring(0, words.offsetByCodePoints(0, MOST));
    }

    /** A pattern that matches the words anywhere: the characters that mean something to LIKE are taken literally. */
    public static String like(String words) {
        return "%" + words.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }
}
