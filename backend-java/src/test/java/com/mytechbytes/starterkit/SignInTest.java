package com.mytechbytes.starterkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.command.SampleData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** Joining and signing in, as a browser does it. */
class SignInTest extends IntegrationTest {

    private static final String PASSWORD = "a first long password";
    private static final String LINK = "#token=([A-Za-z0-9_-]+)";

    @Autowired
    SampleData samples;

    @BeforeEach
    void emptyMailbox() {
        mailbox.clear();
    }

    private Browser browser() {
        return new Browser(port, ORIGIN);
    }

    private static String address() {
        return "person-" + UUID.randomUUID() + "@example.com";
    }

    private String registration(String email, String password) {
        return json.writeValueAsString(Map.of("firstName", "Nia", "lastName", "Park", "email", email,
                "password", password, "acceptTerms", true));
    }

    private String body(Map<String, ?> values) {
        return json.writeValueAsString(values);
    }

    /** Someone who has joined and confirmed their address, signed in. */
    private Browser joined(String email) {
        var browser = browser();
        assertThat(browser.post("/auth/register", registration(email, PASSWORD)).statusCode()).isEqualTo(200);
        var token = mailbox.find(dispatcher, email, LINK);
        var verified = browser.post("/auth/email/verify", body(Map.of("token", token, "password", PASSWORD)));
        assertThat(status(verified)).isEqualTo("signed_in");
        return browser;
    }

    private String status(java.net.http.HttpResponse<String> response) {
        return body(response).path("status").asString();
    }

    private JsonNode me(Browser browser) {
        var answer = browser.get("/auth/me");
        assertThat(answer.statusCode()).as(answer.body()).isEqualTo(200);
        return body(answer);
    }

    private int count(String sql, Object... values) {
        return jdbc.queryForObject(sql, Integer.class, values);
    }

    @Test
    void joinsByEmailConfirmsAndIsSignedIn() {
        var email = address();
        var browser = browser();

        var registered = browser.post("/auth/register", registration(email, PASSWORD));
        assertThat(status(registered)).isEqualTo("verification_required");
        assertThat(registered.body()).doesNotContain("session");
        assertThat(browser.cookies).isEmpty();
        // Nothing can be done before the address is confirmed.
        var early = browser.post("/auth/login", body(Map.of("email", email, "password", PASSWORD)));
        assertThat(errorCode(early)).isEqualTo("email_unverified");

        var token = mailbox.find(dispatcher, email, LINK);
        assertThat(body(browser.post("/auth/email/check", body(Map.of("token", token)))).path("purpose").asString())
                .isEqualTo("register");
        var wrong = browser.post("/auth/email/verify", body(Map.of("token", token, "password", "not that password")));
        assertThat(wrong.statusCode()).isEqualTo(422);
        var verified = browser.post("/auth/email/verify", body(Map.of("token", token, "password", PASSWORD)));
        assertThat(status(verified)).isEqualTo("signed_in");
        assertThat(browser.set).anyMatch(c -> c.startsWith("__Secure-access_token=") && c.contains("Path=/api;")
                && c.contains("HttpOnly") && c.contains("Secure") && c.contains("SameSite=Lax"));
        assertThat(browser.set).anyMatch(c -> c.startsWith("__Secure-refresh_token=")
                && c.contains("Path=/api/v1/auth"));
        // A link works once.
        assertThat(browser().post("/auth/email/verify", body(Map.of("token", token, "password", PASSWORD))).statusCode())
                .isEqualTo(410);

        var session = me(browser);
        assertThat(session.path("user").path("name").asString()).isEqualTo("Nia Park");
        assertThat(session.path("user").path("emailVerified").asBoolean()).isTrue();
        assertThat(session.path("user").path("roleName").asString()).isEqualTo("User");
        assertThat(session.path("permissions").toString()).contains("own:profile.profile.read").doesNotContain("platform:");
        assertThat(session.path("teams").size()).isEqualTo(1);
        assertThat(session.path("teams").get(0).path("name").asString()).isEqualTo("Nia Park's team");
        assertThat(session.path("teams").get(0).path("roleName").asString()).isEqualTo("Team Owner");
        assertThat(session.path("activeTeamId").asString()).isEqualTo(session.path("teams").get(0).path("id").asString());
        assertThat(session.path("teamPermissions").toString()).contains("team:teams.ownership.update");

        var user = UUID.fromString(session.path("user").path("id").asString());
        assertThat(count("SELECT count(*) FROM consents WHERE user_id = ?", user)).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM notifications WHERE user_id = ?", user)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM user_credentials WHERE user_id = ? AND password_hash LIKE '$argon2id$%'",
                user)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM audit_logs WHERE actor_user_id = ? AND action = 'session.started'", user))
                .isEqualTo(1);
        // Messages are stored encrypted and forgotten once sent.
        assertThat(count("SELECT count(*) FROM notification_deliveries WHERE content_encrypted IS NOT NULL"
                + " AND status = 'sent'")).isZero();
    }

    @Test
    void answersTheSameForAnAddressThatIsTaken() {
        var email = address();
        joined(email);
        mailbox.clear();

        var again = browser().post("/auth/register", registration(email.toUpperCase(), "another long password"));

        assertThat(again.body()).isEqualTo("{\"status\":\"verification_required\"}");
        assertThat(mailbox.to(dispatcher, email)).singleElement()
                .satisfies(message -> assertThat(message.subject()).startsWith("You already have an account"));
        assertThat(count("SELECT count(*) FROM users WHERE lower(email) = ?", email)).isEqualTo(1);
    }

    @Test
    void saysWhatIsWrongWithARegistration() {
        var answer = browser().post("/auth/register", "{\"email\":\"nope\",\"password\":\"short\"}");
        assertThat(answer.statusCode()).isEqualTo(422);
        var fields = body(answer).path("error").path("fields");
        assertThat(fields.path("firstName").asString()).isEqualTo("Enter your first name.");
        assertThat(fields.path("email").asString()).isEqualTo("Enter a valid email address.");
        assertThat(fields.path("password").asString()).isEqualTo("Use 8 to 128 characters.");
        assertThat(fields.path("acceptTerms").asString()).startsWith("Accept the terms");
    }

    @Test
    void renewsASignInOnceForEachTokenAndEndsItOnReuse() {
        var browser = joined(address());
        var first = browser.cookies.get("__Secure-refresh_token");

        assertThat(browser.post("/auth/refresh", null).statusCode()).isEqualTo(204);
        var second = browser.cookies.get("__Secure-refresh_token");
        assertThat(second).isNotEqualTo(first);
        me(browser);

        // The replaced token, moments later: two tabs at once. A new access token, and no new refresh token.
        var tab = browser();
        tab.cookies.put("__Secure-refresh_token", first);
        assertThat(tab.post("/auth/refresh", null).statusCode()).isEqualTo(204);
        assertThat(tab.cookies.get("__Secure-refresh_token")).isEqualTo(first);

        // Later, it can only be a copy: the sign-in ends for both holders.
        jdbc.update("UPDATE refresh_tokens SET used_at = used_at - interval '1 minute' WHERE used_at IS NOT NULL");
        var thief = browser();
        thief.cookies.put("__Secure-refresh_token", first);
        assertThat(thief.post("/auth/refresh", null).statusCode()).isEqualTo(401);
        assertThat(browser.get("/auth/me").statusCode()).isEqualTo(401);
        assertThat(browser.post("/auth/refresh", null).statusCode()).isEqualTo(401);
        assertThat(count("SELECT count(*) FROM user_sessions WHERE revoke_reason = 'token_reuse'")).isPositive();
    }

    @Test
    void signsOutOneDeviceOrAll() {
        var email = address();
        var laptop = joined(email);
        var phone = browser();
        phone.agent = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like "
                + "Gecko) Version/18.0 Mobile/15E148 Safari/604.1";
        mailbox.clear();
        assertThat(status(phone.post("/auth/login",
                body(Map.of("email", email, "password", PASSWORD, "remember", true))))).isEqualTo("signed_in");
        assertThat(phone.set).anyMatch(c -> c.startsWith("__Secure-refresh_token=") && c.contains("Max-Age=2"));
        assertThat(mailbox.to(dispatcher, email)).anyMatch(m -> m.text().contains("Safari on iOS"));
        var token = phone.cookies.get("__Secure-access_token");

        assertThat(phone.post("/auth/logout", null).statusCode()).isEqualTo(204);
        assertThat(phone.cookies).isEmpty();
        // The token itself is no use any more.
        phone.cookies.put("__Secure-access_token", token);
        assertThat(phone.get("/auth/me").statusCode()).isEqualTo(401);
        me(laptop);

        var other = browser();
        other.post("/auth/login", body(Map.of("email", email, "password", PASSWORD)));
        assertThat(laptop.post("/auth/logout-all", null).statusCode()).isEqualTo(204);
        assertThat(other.get("/auth/me").statusCode()).isEqualTo(401);
    }

    @Test
    void refusesWrongCredentialsAndLocksForAWhile() {
        var email = address();
        joined(email);
        var guesser = browser();
        var wrong = body(Map.of("email", email, "password", "a wrong password"));
        var unknown = body(Map.of("email", address(), "password", "a wrong password"));

        var first = guesser.post("/auth/login", wrong);
        assertThat(first.statusCode()).isEqualTo(401);
        assertThat(guesser.post("/auth/login", unknown).body()).isEqualTo(first.body());
        for (var i = 0; i < 4; i++) {
            guesser.post("/auth/login", wrong);
        }
        var locked = guesser.post("/auth/login", body(Map.of("email", email, "password", PASSWORD)));
        assertThat(locked.statusCode()).isEqualTo(429);
        assertThat(locked.headers().firstValue("Retry-After")).isPresent();
        // The owner, from somewhere else, is not held back.
        assertThat(status(browser().post("/auth/login", body(Map.of("email", email, "password", PASSWORD)))))
                .isEqualTo("signed_in");
    }

    @Test
    void replacesAForgottenPasswordAndSignsEveryDeviceOut() {
        var email = address();
        var signedIn = joined(email);
        var browser = browser();
        mailbox.clear();

        assertThat(browser.post("/auth/password/forgot", body(Map.of("email", address()))).statusCode()).isEqualTo(204);
        assertThat(browser.post("/auth/password/forgot", body(Map.of("email", email))).statusCode()).isEqualTo(204);
        var token = mailbox.find(dispatcher, email, "reset-password" + LINK);
        assertThat(body(browser.post("/auth/password/check", body(Map.of("token", token)))).path("email").asString())
                .isEqualTo(email);
        var reset = body(Map.of("token", token, "password", "a second long password"));
        assertThat(browser.post("/auth/password/reset", reset).statusCode()).isEqualTo(204);
        assertThat(browser.post("/auth/password/reset", reset).statusCode()).isEqualTo(410);

        assertThat(signedIn.get("/auth/me").statusCode()).isEqualTo(401);
        assertThat(browser.post("/auth/login", body(Map.of("email", email, "password", PASSWORD))).statusCode())
                .isEqualTo(401);
        assertThat(status(browser.post("/auth/login",
                body(Map.of("email", email, "password", "a second long password"))))).isEqualTo("signed_in");
    }

    @Test
    void joinsWithAMobileNumber() {
        var browser = browser();
        var number = "98" + (10_000_000 + (int) (Math.random() * 80_000_000));
        var texts = "91" + number + "@sms.test";

        var config = body(browser.get("/auth/config"));
        assertThat(config.path("mobile").path("defaultCountry").asString()).isEqualTo("IN");
        assertThat(config.path("providers").toString()).isEqualTo("[\"google\"]");

        var sent = browser.post("/auth/otp/request", body(Map.of("phone", number)));
        assertThat(body(sent).path("phone").asString()).isEqualTo("+91" + number);
        // Another cannot be asked for at once.
        assertThat(browser.post("/auth/otp/request", body(Map.of("phone", number))).statusCode()).isEqualTo(429);
        var code = mailbox.find(dispatcher, texts, "\\b(\\d{6})\\b");

        var wrongCode = code.equals("000000") ? "111111" : "000000";
        var wrong = browser.post("/auth/otp/verify", body(Map.of("phone", number, "code", wrongCode)));
        assertThat(errorCode(wrong)).isEqualTo("invalid_code");
        assertThat(wrong.body()).contains("4 tries left");
        var right = browser.post("/auth/otp/verify", body(Map.of("phone", number, "code", code)));
        assertThat(status(right)).isEqualTo("registration_required");
        assertThat(body(browser.get("/auth/registration")).path("phone").asString()).isEqualTo("+91" + number);

        var done = browser.post("/auth/registration", body(Map.of("firstName", "Ravi", "acceptTerms", true)));
        assertThat(status(done)).isEqualTo("signed_in");
        assertThat(me(browser).path("user").path("phone").asString()).isEqualTo("+91" + number);
        // The code is spent.
        assertThat(errorCode(browser().post("/auth/otp/verify", body(Map.of("phone", number, "code", code)))))
                .isEqualTo("invalid_code");
    }

    private Map<String, String> query(String url) {
        var out = new HashMap<String, String>();
        var query = URI.create(url).getRawQuery();
        if (query != null) {
            for (var pair : query.split("&")) {
                var parts = pair.split("=", 2);
                out.put(parts[0], URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
            }
        }
        return out;
    }

    /** Goes to the stand-in provider and comes back with its answer; returns where the browser is then sent. */
    private String visit(Browser browser, String start, Map<String, Object> claims) {
        var provider = FakeProvider.shared();
        var departed = browser.send("GET", "/api/v1/auth/oauth/google/start" + start, null);
        assertThat(departed.statusCode()).isEqualTo(303);
        var asked = query(departed.headers().firstValue("Location").orElseThrow());
        provider.claims = new HashMap<>(claims);
        provider.nonce = asked.get("nonce");
        provider.challenge = asked.get("code_challenge");
        var back = browser.send("GET", "/api/v1/auth/oauth/google/callback?code=the-code&state=" + asked.get("state"),
                null);
        assertThat(back.statusCode()).isEqualTo(303);
        return back.headers().firstValue("Location").orElseThrow();
    }

    @Test
    void joinsThroughAProviderThatVouchesForTheAddress() {
        var browser = browser();
        var email = address();
        var claims = Map.<String, Object>of("sub", "g-" + email, "email", email, "email_verified", true,
                "given_name", "Gita", "family_name", "Rao");

        assertThat(visit(browser, "", claims)).isEqualTo(ORIGIN + "/complete-profile");
        var pending = body(browser.get("/auth/registration"));
        assertThat(pending.path("emailLocked").asBoolean()).isTrue();
        assertThat(pending.path("firstName").asString()).isEqualTo("Gita");
        var done = browser.post("/auth/registration",
                body(Map.of("firstName", "Gita", "email", address(), "acceptTerms", true)));
        assertThat(status(done)).isEqualTo("signed_in");
        // The proven address is the account's, whatever the form said.
        assertThat(me(browser).path("user").path("email").asString()).isEqualTo(email);

        var again = browser();
        assertThat(visit(again, "?next=/teams", claims)).isEqualTo(ORIGIN + "/teams");
        assertThat(me(again).path("user").path("email").asString()).isEqualTo(email);
    }

    @Test
    void connectsAProviderOnlyAfterProofOfTheAccount() {
        var email = address();
        joined(email);
        var browser = browser();
        var claims = Map.<String, Object>of("sub", "g-" + email, "email", email, "email_verified", true);

        assertThat(visit(browser, "", claims)).isEqualTo(ORIGIN + "/link-account");
        assertThat(browser.get("/auth/me").statusCode()).isEqualTo(401);
        assertThat(body(browser.get("/auth/link")).path("provider").asString()).isEqualTo("google");
        var signedIn = browser.post("/auth/login", body(Map.of("email", email, "password", PASSWORD, "link", true)));
        assertThat(status(signedIn)).isEqualTo("signed_in");
        assertThat(count("SELECT count(*) FROM user_identities i JOIN users u ON u.id = i.user_id WHERE u.email = ?",
                email)).isEqualTo(1);
        assertThat(visit(browser(), "", claims)).isEqualTo(ORIGIN + "/");
    }

    @Test
    void believesNothingItCannotCheck() throws Exception {
        var provider = FakeProvider.shared();
        var claims = Map.<String, Object>of("sub", "g-forged", "email", address());
        provider.forged = true;
        try {
            assertThat(visit(browser(), "", claims)).isEqualTo(ORIGIN + "/auth/callback?error=failed");
        } finally {
            provider.forged = false;
        }
        for (var wrong : java.util.List.of(Map.entry("aud", (Object) "another-application"),
                Map.entry("iss", (Object) "https://elsewhere.example"), Map.entry("nonce", (Object) "another"))) {
            var changed = new HashMap<>(claims);
            changed.put(wrong.getKey(), wrong.getValue());
            var browser = browser();
            var departed = browser.send("GET", "/api/v1/auth/oauth/google/start", null);
            var asked = query(departed.headers().firstValue("Location").orElseThrow());
            provider.nonce = asked.get("nonce");
            provider.challenge = asked.get("code_challenge");
            provider.claims = changed;
            var back = browser.send("GET",
                    "/api/v1/auth/oauth/google/callback?code=the-code&state=" + asked.get("state"), null);
            assertThat(back.headers().firstValue("Location").orElseThrow()).as(wrong.getKey())
                    .endsWith("/auth/callback?error=failed");
        }
        // Another browser cannot bring the answer back, and an answer is taken once.
        var leaver = browser();
        var asked = query(leaver.send("GET", "/api/v1/auth/oauth/google/start", null).headers()
                .firstValue("Location").orElseThrow());
        var stolen = browser().send("GET",
                "/api/v1/auth/oauth/google/callback?code=the-code&state=" + asked.get("state"), null);
        assertThat(stolen.headers().firstValue("Location").orElseThrow()).endsWith("error=expired");
        assertThat(leaver.send("GET", "/api/v1/auth/oauth/google/callback?code=the-code&state=" + asked.get("state"),
                null).headers().firstValue("Location").orElseThrow()).endsWith("error=expired");
        // A provider that is not set up is nowhere; a posted answer needs no header, only the state and cookie.
        assertThat(browser().send("GET", "/api/v1/auth/oauth/apple/start", null).headers().firstValue("Location")
                .orElseThrow()).endsWith("error=failed");
        var posted = send("POST", "/api/v1/auth/oauth/google/callback", "state=x&code=y",
                "Content-Type", "application/x-www-form-urlencoded", "Origin", "https://elsewhere.example");
        assertThat(posted.statusCode()).isEqualTo(303);
        assertThat(posted.headers().firstValue("Location").orElseThrow()).endsWith("error=expired");
    }

    @Test
    void triesAMessageAgainWhenItCannotBeSent() {
        var email = address();
        mailbox.down = true;
        browser().post("/auth/register", registration(email, PASSWORD));
        assertThat(mailbox.to(dispatcher, email)).isEmpty();
        var waiting = "SELECT count(*) FROM notification_deliveries WHERE destination = ? AND status = 'pending'"
                + " AND attempts = 1 AND next_attempt_at > now() AND content_encrypted IS NOT NULL";
        assertThat(count(waiting, email)).isEqualTo(1);

        mailbox.down = false;
        jdbc.update("UPDATE notification_deliveries SET next_attempt_at = now() WHERE destination = ?", email);
        assertThat(mailbox.to(dispatcher, email)).hasSize(1);
    }

    @Test
    void makesTheSampleAccountsOnce() {
        var made = samples.seed("sample password 123");
        assertThat(samples.seed("sample password 123")).isEmpty();
        assertThat(made.size()).isIn(0, 6);
        var admin = browser();
        assertThat(status(admin.post("/auth/login",
                body(Map.of("email", "superadmin@example.com", "password", "sample password 123")))))
                .isEqualTo("signed_in");
        assertThat(me(admin).path("permissions").toString()).contains("platform:users.user.delete");
        assertThat(count("SELECT count(*) FROM team_members m JOIN teams t ON t.id = m.team_id JOIN users u ON u.id = t.owner_user_id"
                + " WHERE t.name = 'Acme' AND u.email = 'owner@example.com'"))
                .isEqualTo(3);
    }
}
