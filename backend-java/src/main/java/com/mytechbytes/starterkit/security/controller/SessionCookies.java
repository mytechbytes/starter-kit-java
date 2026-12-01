package com.mytechbytes.starterkit.security.controller;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;

import com.mytechbytes.starterkit.config.Settings;
import com.mytechbytes.starterkit.security.dto.SessionTokens;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * Puts tokens in the browser, where scripts cannot read them. The access token goes with every request to the API, the
 * refresh token only to the sign-in addresses.
 */
@Component
public class SessionCookies {

    private static final String ACCESS = "access_token";
    private static final String REFRESH = "refresh_token";
    private static final String VIEW = "support_token";
    /**
     * Outlasts the view itself, so that the server can say it has ended rather than the browser quietly forgetting it and
     * the next request being made as whoever was looking.
     */
    private static final Duration VIEW_KEPT = Duration.ofHours(24);
    private static final String ACCESS_PATH = "/api";
    private static final String REFRESH_PATH = "/api/v1/auth";

    private final boolean secure;
    private final Clock clock;

    SessionCookies(Settings settings, Clock clock) {
        // Secure whenever the application is served over https.
        this.secure = settings.appOrigin().startsWith("https://");
        this.clock = clock;
    }

    /** The prefix makes browsers refuse a cookie of this name that was not set securely. */
    private String name(String base) {
        return secure ? "__Secure-" + base : base;
    }

    private void add(HttpServletResponse response, String name, String value, String path, Duration lifetime) {
        var cookie = ResponseCookie.from(name(name), value).path(path).httpOnly(true).secure(secure).sameSite("Lax");
        if (lifetime != null) {
            cookie.maxAge(lifetime);
        }
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.build().toString());
    }

    private Duration until(Instant end) {
        var left = Duration.between(clock.instant(), end);
        return left.getSeconds() < 1 ? Duration.ofSeconds(1) : left;
    }

    /** Unless the person asked to be remembered, the cookies go when the browser closes. */
    public void set(HttpServletResponse response, SessionTokens tokens) {
        add(response, ACCESS, tokens.access(), ACCESS_PATH, tokens.remember() ? until(tokens.accessExpires()) : null);
        if (tokens.refresh() != null) {
            add(response, REFRESH, tokens.refresh(), REFRESH_PATH,
                    tokens.remember() ? until(tokens.refreshExpires()) : null);
        }
    }

    public void clear(HttpServletResponse response) {
        add(response, ACCESS, "", ACCESS_PATH, Duration.ZERO);
        add(response, REFRESH, "", REFRESH_PATH, Duration.ZERO);
        clearSupport(response);
    }

    /**
     * Stores the token of a view of someone else's account, beside the sign-in of whoever is looking. While it is there,
     * requests are made as that view.
     */
    public void setSupport(HttpServletResponse response, SessionTokens tokens) {
        add(response, VIEW, tokens.access(), ACCESS_PATH, VIEW_KEPT);
    }

    public void clearSupport(HttpServletResponse response) {
        add(response, VIEW, "", ACCESS_PATH, Duration.ZERO);
    }

    /** The request's token of a view, or "". */
    public String support(HttpServletRequest request) {
        return value(request, name(VIEW));
    }

    private static String value(HttpServletRequest request, String name) {
        var cookies = request.getCookies();
        return cookies == null ? "" : Arrays.stream(cookies).filter(cookie -> cookie.getName().equals(name))
                .map(Cookie::getValue).findFirst().orElse("");
    }

    public String access(HttpServletRequest request) {
        return value(request, name(ACCESS));
    }

    public String refresh(HttpServletRequest request) {
        return value(request, name(REFRESH));
    }
}
