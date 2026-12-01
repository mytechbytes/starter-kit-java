package com.mytechbytes.starterkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Asking people to show that they are people: joining always, and the other ways in after repeated tries. */
class CaptchaTest extends IntegrationTest {

    @Autowired
    Doorkeeper doorkeeper;

    @BeforeEach
    void ask() {
        doorkeeper.asking = true;
    }

    @AfterEach
    void stopAsking() {
        doorkeeper.asking = false;
    }

    private String body(Map<String, ?> values) {
        return json.writeValueAsString(values);
    }

    private void asked(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(403);
        assertThat(errorCode(response)).isEqualTo("captcha_required");
    }

    @Test
    void asksEveryoneWhoJoins() {
        var browser = new Browser(port, ORIGIN);
        assertThat(body(browser.get("/auth/config")).path("captcha").path("siteKey").asString())
                .isEqualTo("site-key-for-tests");
        var email = "human-" + UUID.randomUUID() + "@example.com";
        var form = new java.util.HashMap<String, Object>(Map.of("firstName", "Hu", "lastName", "Man", "email", email,
                "password", Person.PASSWORD, "acceptTerms", true));
        asked(browser.post("/auth/register", body(form)));
        form.put("captchaToken", "human:sign_in");
        asked(browser.post("/auth/register", body(form)));
        form.put("captchaToken", "unreachable");
        assertThat(errorCode(browser.post("/auth/register", body(form)))).isEqualTo("provider_unavailable");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ?", Integer.class, email)).isZero();
        form.put("captchaToken", "human:register");
        assertThat(browser.post("/auth/register", body(form)).statusCode()).isEqualTo(200);
    }

    @Test
    void asksAfterWrongPasswords() {
        var browser = new Browser(port, ORIGIN);
        var email = "nobody-" + UUID.randomUUID() + "@example.com";
        var wrong = Map.<String, Object>of("email", email, "password", "not the password");
        for (var i = 0; i < 3; i++) {
            assertThat(browser.post("/auth/login", body(wrong)).statusCode()).isEqualTo(401);
        }
        asked(browser.post("/auth/login", body(wrong)));
        var shown = new java.util.HashMap<>(wrong);
        shown.put("captchaToken", "human:sign_in");
        assertThat(browser.post("/auth/login", body(shown)).statusCode()).isEqualTo(401);
    }

    @Test
    void asksAfterSeveralMessages() {
        var browser = new Browser(port, ORIGIN);
        var request = body(Map.of("email", "someone-" + UUID.randomUUID() + "@example.com"));
        for (var i = 0; i < 3; i++) {
            assertThat(browser.post("/auth/password/forgot", request).statusCode()).isEqualTo(204);
        }
        asked(browser.post("/auth/password/forgot", request));
        asked(browser.post("/auth/verification/resend", request));
        asked(browser.post("/auth/otp/request", body(Map.of("phone", "+919000000001"))));
    }
}
