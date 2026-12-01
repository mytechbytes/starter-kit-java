package com.mytechbytes.starterkit.common.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;

/** The API key a request carries: the Authorization header, as "Bearer sk_…". */
public final class KeyHeader {

    /** Begins every key, so that one is known for what it is wherever it turns up. */
    public static final String PREFIX = "sk_";

    private KeyHeader() {
    }

    /** The key a request carries, or "" if it carries none. */
    public static String of(HttpServletRequest request) {
        var header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || header.length() < 7 || !header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return "";
        }
        var token = header.substring(7).strip();
        return token.startsWith(PREFIX) ? token : "";
    }
}
