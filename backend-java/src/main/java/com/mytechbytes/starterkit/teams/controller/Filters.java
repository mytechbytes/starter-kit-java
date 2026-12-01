package com.mytechbytes.starterkit.teams.controller;

import java.util.Arrays;
import java.util.Map;

import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.text.Message;

/** Filters of a list that have a few values. */
final class Filters {

    private Filters() {
    }

    /** The value, or "" for none; anything else is refused. */
    static String oneOf(String name, String value, String... allowed) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        if (!Arrays.asList(allowed).contains(value)) {
            throw ApiException.field(name, Message.ONE_OF, Map.of("value1", String.join(", ", allowed)));
        }
        return value;
    }
}
