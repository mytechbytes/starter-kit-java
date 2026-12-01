package com.mytechbytes.starterkit.admin.controller;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.text.Message;

/** The filters of the administration lists, as an address gives them. An empty one narrows nothing. */
final class Filters {

    private Filters() {
    }

    private static ApiException refused(String name) {
        return ApiException.invalid(Map.of(name, Message.CHOOSE_OPTION), Message.CHOOSE_OPTION);
    }

    static String oneOf(String name, String value, String... allowed) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        if (!List.of(allowed).contains(value)) {
            throw refused(name);
        }
        return value;
    }

    static UUID id(String name, String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        try {
            if (value.length() == 36) {
                return UUID.fromString(value);
            }
        } catch (IllegalArgumentException e) {
            // said below
        }
        throw refused(name);
    }
}
