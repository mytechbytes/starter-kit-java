package com.mytechbytes.starterkit.auth.controller;

import java.time.Duration;
import java.util.Arrays;

import com.mytechbytes.starterkit.config.Settings;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/** The cookies that carry a step not yet finished. */
@Component
class FlowCookies {

    static final String REGISTRATION = "registration_token";
    static final String LINK = "link_token";
    static final String BINDING = "oauth_binding";
    static final String CHALLENGE = "mfa_token";
    private static final String PATH = "/api/v1/auth";

    private final boolean secure;

    FlowCookies(Settings settings) {
        this.secure = settings.appOrigin().startsWith("https://");
    }

    boolean secure() {
        return secure;
    }

    void set(HttpServletResponse response, String name, String value, Duration lifetime, String sameSite) {
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(name, value).path(PATH).httpOnly(true)
                .secure(secure).sameSite(sameSite).maxAge(lifetime).build().toString());
    }

    /**
     * Binds a visit to a provider to this browser. A provider that answers by cross-site form submission needs a cookie
     * the browser sends with one, which is only possible over https.
     */
    void depart(HttpServletResponse response, String binding, boolean formPost) {
        set(response, BINDING, binding, Duration.ofMinutes(10), formPost && secure ? "None" : "Lax");
    }

    void clear(HttpServletResponse response, String name) {
        set(response, name, "", Duration.ZERO, "Lax");
    }

    String value(HttpServletRequest request, String name) {
        var cookies = request.getCookies();
        return cookies == null ? "" : Arrays.stream(cookies).filter(cookie -> cookie.getName().equals(name))
                .map(Cookie::getValue).findFirst().orElse("");
    }
}
