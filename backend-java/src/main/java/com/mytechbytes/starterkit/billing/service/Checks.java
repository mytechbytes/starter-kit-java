package com.mytechbytes.starterkit.billing.service;

import com.mytechbytes.starterkit.common.text.Sentence;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;

import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.text.Message;

/** What several billing changes ask of what they are sent. */
public final class Checks {

    private Checks() {
    }

    /** A day written as 2026-01-31; null for nothing. */
    public static LocalDate day(String field, String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        try {
            if (value.length() == 10) {
                return LocalDate.parse(value);
            }
        } catch (DateTimeParseException e) {
            // said below
        }
        throw ApiException.field(ErrorCode.VALIDATION_FAILED, field, Message.ENTER_DATE);
    }

    static String trimmed(String text) {
        return text == null ? "" : text.strip();
    }

    static boolean longerThan(String text, int most) {
        return text.codePointCount(0, text.length()) > most;
    }

    static ApiException field(String name, Sentence message) {
        return ApiException.field(ErrorCode.VALIDATION_FAILED, name, message);
    }

    static ApiException conflict(Sentence message) {
        return ApiException.of(ErrorCode.CONFLICT, message);
    }
}
