package com.mytechbytes.starterkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.command.SampleData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** What a signed-in person does to their own account: what they sign in with, where they are signed in, and leaving. */
class AccountTest extends IntegrationTest {

    private static final String NEXT = "a second long password";
    private static final String LINK = "#token=([A-Za-z0-9_-]+)";

    @Autowired
    SampleData samples;

    @BeforeEach
    void emptyMailbox() {
        mailbox.clear();
    }

    private String body(Object... pairs) {
        var values = new LinkedHashMap<String, Object>();
        for (var i = 0; i < pairs.length; i += 2) {
            values.put((String) pairs[i], pairs[i + 1]);
        }
        return json.writeValueAsString(values);
    }

    private JsonNode ok(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return body(response);
    }

    private static void done(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(204);
    }

    private void refused(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(errorCode(response)).as(response.body()).isEqualTo(code);
    }

    private Browser browser() {
        return new Browser(port, ORIGIN);
    }

    private HttpResponse<String> signIn(Browser browser, String email, String password) {
        return browser.post("/auth/login", body("email", email, "password", password));
    }

    private static HttpResponse<String> delete(Browser browser, String path, String body) {
        return browser.send("DELETE", "/api/v1" + path, body);
    }

    private Browser anotherDevice(Person person) {
        var other = browser();
        assertThat(ok(signIn(other, person.email(), Person.PASSWORD)).path("status").asString()).isEqualTo("signed_in");
        return other;
    }

    @Test
    void changesThePasswordAndSignsOtherDevicesOut() {
        var person = Person.join(this, "Pia");
        var other = anotherDevice(person);
        var browser = person.browser();

        var wrong = browser.post("/profile/password", body("currentPassword", "not it at all", "newPassword", NEXT));
        assertThat(wrong.statusCode()).isEqualTo(422);
        assertThat(body(wrong).path("error").path("fields").has("currentPassword")).isTrue();
        done(browser.post("/profile/password", body("currentPassword", Person.PASSWORD, "newPassword", NEXT)));

        ok(browser.get("/auth/me"));
        assertThat(other.get("/auth/me").statusCode()).isEqualTo(401);
        assertThat(signIn(browser(), person.email(), Person.PASSWORD).statusCode()).isEqualTo(401);
        ok(signIn(browser(), person.email(), NEXT));
        assertThat(mailbox.to(dispatcher, person.email())).anyMatch(m -> m.subject().toLowerCase().contains("password"));
    }

    @Test
    void movesToANewAddressOnlyOnceItsLinkIsFollowed() {
        var person = Person.join(this, "Eli");
        var other = anotherDevice(person);
        var browser = person.browser();
        var next = "new-" + UUID.randomUUID() + "@example.com";

        done(browser.post("/profile/email", body("email", next, "currentPassword", Person.PASSWORD)));
        var overview = ok(browser.get("/security"));
        assertThat(overview.path("pendingEmail").asString()).isEqualTo(next);
        assertThat(overview.path("email").asString()).isEqualTo(person.email());

        var token = mailbox.find(dispatcher, next, LINK);
        // The link is of use only to whoever is signed in to the account.
        assertThat(browser().post("/auth/email/verify", body("token", token)).statusCode()).isEqualTo(401);
        mailbox.clear();
        assertThat(ok(browser.post("/auth/email/verify", body("token", token))).path("status").asString())
                .isEqualTo("verified");
        assertThat(ok(browser.get("/security")).path("email").asString()).isEqualTo(next);
        assertThat(other.get("/auth/me").statusCode()).isEqualTo(401);
        // The old address is told.
        assertThat(mailbox.to(dispatcher, person.email())).anyMatch(m -> m.text().contains(next));
    }

    @Test
    void answersTheSameForAnAddressSomeoneElseUses() {
        var person = Person.join(this, "Ada");
        var taken = Person.join(this, "Bo");
        mailbox.clear();

        done(person.browser().post("/profile/email",
                body("email", taken.email(), "currentPassword", Person.PASSWORD)));
        assertThat(ok(person.browser().get("/security")).path("pendingEmail").asString()).isEqualTo(taken.email());
        // Only the owner of the address learns of it, and receives no link that would move it.
        assertThat(mailbox.to(dispatcher, taken.email())).hasSize(1).allMatch(m -> !m.text().contains("verify-email"));
        done(delete(person.browser(), "/profile/email/pending", null));
        assertThat(ok(person.browser().get("/security")).path("pendingEmail").isNull()).isTrue();
    }

    @Test
    void addsAndRemovesAMobileNumberAndKeepsAWayIn() {
        var person = Person.join(this, "Mo");
        var browser = person.browser();
        var number = "+9198" + String.format("%08d", Math.abs(person.id().hashCode()) % 100_000_000);

        var sent = ok(browser.post("/profile/phone/code",
                body("phone", number, "country", "IN", "currentPassword", Person.PASSWORD)));
        var phone = sent.path("phone").asString();
        var code = mailbox.find(dispatcher, phone.replace("+", "") + "@sms.test", "([0-9]{6})");
        assertThat(browser.post("/profile/phone/verify", body("phone", phone, "code",
                code.equals("000000") ? "111111" : "000000")).statusCode()).isEqualTo(422);
        done(browser.post("/profile/phone/verify", body("phone", phone, "code", code)));
        assertThat(ok(browser.get("/security")).path("phone").asString()).isEqualTo(phone);

        done(delete(browser, "/profile/phone", body("currentPassword", Person.PASSWORD)));
        // An account whose only way in is its number keeps it.
        jdbc.update("UPDATE users SET phone = ?, phone_verified_at = now() WHERE id = ?", phone, person.id());
        jdbc.update("DELETE FROM user_credentials WHERE user_id = ?", person.id());
        refused(delete(browser, "/profile/phone", body("currentPassword", "")), 409, "conflict");
    }

    @Test
    void listsWhereOneIsSignedInAndEndsADevice() {
        var person = Person.join(this, "Sol");
        var other = anotherDevice(person);
        var browser = person.browser();
        signIn(browser(), person.email(), "not the password");

        var sessions = ok(browser.get("/security/sessions")).path("items");
        assertThat(sessions.size()).isEqualTo(2);
        String away = null;
        for (var session : sessions) {
            assertThat(session.path("browser").asString()).isEqualTo("Chrome");
            if (!session.path("current").asBoolean()) {
                away = session.path("id").asString();
            }
        }
        var stranger = Person.join(this, "Ty");
        assertThat(delete(stranger.browser(), "/security/sessions/" + away, null).statusCode()).isEqualTo(404);
        done(delete(browser, "/security/sessions/" + away, null));
        assertThat(other.get("/auth/me").statusCode()).isEqualTo(401);
        assertThat(ok(browser.get("/security/sessions")).path("items").size()).isEqualTo(1);

        var failed = ok(browser.get("/security/logins?status=failed"));
        assertThat(failed.path("total").asInt()).isEqualTo(1);
        assertThat(failed.path("items").get(0).path("reason").asString()).isEqualTo("wrong_credentials");
        assertThat(ok(browser.get("/security/logins?pageSize=1&page=2&sort=at")).path("items").size()).isEqualTo(1);
        assertThat(browser.get("/security/logins?sort=ip").statusCode()).isEqualTo(422);
        assertThat(ok(browser.get("/security/activity")).path("items").toString()).contains("signed a device out");
    }

    /** The code two-step verification was last switched on with. */
    private String switchedOnWith;

    /** Switches two-step verification on, and returns the secret and the recovery codes. */
    private Map.Entry<String, JsonNode> twoStep(Person person) {
        var setup = ok(person.browser().post("/security/mfa/setup", body("currentPassword", Person.PASSWORD)));
        var secret = setup.path("secret").asString();
        assertThat(setup.path("url").asString()).startsWith("otpauth://totp/").contains("secret=" + secret);
        assertThat(setup.path("qr").asString()).startsWith("data:image/png;base64,");
        switchedOnWith = Person.code(secret, -1);
        var on = ok(person.browser().post("/security/mfa/enable", body("code", switchedOnWith)));
        return Map.entry(secret, on.path("recoveryCodes"));
    }

    @Test
    void asksForTheSecondStepOnceItIsOn() {
        var person = Person.join(this, "Tia");
        var other = anotherDevice(person);
        var made = twoStep(person);
        var secret = made.getKey();
        assertThat(made.getValue().size()).isEqualTo(10);
        assertThat(other.get("/auth/me").statusCode()).isEqualTo(401);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_security_settings WHERE user_id = ?"
                + " AND position(?::bytea IN totp_secret_encrypted) = 0", Integer.class, person.id(), secret))
                .isEqualTo(1);

        var browser = browser();
        var first = ok(signIn(browser, person.email(), Person.PASSWORD));
        assertThat(first.path("status").asString()).isEqualTo("mfa_required");
        assertThat(browser.cookies).containsOnlyKeys("mfa_token");
        assertThat(ok(browser.get("/auth/mfa")).path("passkey").asBoolean()).isFalse();
        // The code that switched it on does not work again. The very one: worked out anew, it would be the next one
        // whenever a code's half minute had ended in between.
        refused(browser.post("/auth/mfa/verify", body("code", switchedOnWith)), 422, "invalid_code");
        assertThat(ok(browser.post("/auth/mfa/verify", body("code", Person.code(secret, 0)))).path("status")
                .asString()).isEqualTo("signed_in");
        ok(browser.get("/auth/me"));
        assertThat(browser.get("/auth/mfa").statusCode()).isEqualTo(410);

        // A recovery code works once.
        var recovery = made.getValue().get(0).asString();
        var second = browser();
        signIn(second, person.email(), Person.PASSWORD);
        ok(second.post("/auth/mfa/verify", body("code", recovery.toUpperCase())));
        var third = browser();
        signIn(third, person.email(), Person.PASSWORD);
        refused(third.post("/auth/mfa/verify", body("code", recovery)), 422, "invalid_code");
        assertThat(ok(browser.get("/security")).path("twoStep").path("recoveryCodesLeft").asInt()).isEqualTo(9);

        var fresh = ok(browser.post("/security/mfa/recovery-codes",
                body("currentPassword", Person.PASSWORD, "code", made.getValue().get(1).asString())));
        assertThat(fresh.path("recoveryCodes").size()).isEqualTo(10);
        done(browser.post("/security/mfa/disable",
                body("currentPassword", Person.PASSWORD, "code", fresh.path("recoveryCodes").get(0).asString())));
        assertThat(ok(signIn(browser(), person.email(), Person.PASSWORD)).path("status").asString())
                .isEqualTo("signed_in");
    }

    @Test
    void endsASignInThatGuessesAtTheSecondStep() {
        var person = Person.join(this, "Gus");
        twoStep(person);
        var browser = browser();
        signIn(browser, person.email(), Person.PASSWORD);
        for (var i = 0; i < 5; i++) {
            refused(browser.post("/auth/mfa/verify", body("code", "abcde-fghjk")), 422, "invalid_code");
        }
        refused(browser.post("/auth/mfa/verify", body("code", "abcde-fghjk")), 410, "link_expired");
        assertThat(browser.get("/auth/mfa").statusCode()).isEqualTo(410);
    }

    private JsonNode question(Browser browser, String path, String body) {
        return ok(browser.post(path, body));
    }

    private Authenticator passkeyFor(Person person, String name) {
        var device = new Authenticator();
        var asked = question(person.browser(), "/security/passkeys/options", body("currentPassword", Person.PASSWORD));
        done(person.browser().post("/security/passkeys", body("ceremony", asked.path("ceremony").asString(),
                "name", name, "credential", device.make(asked.path("options")))));
        return device;
    }

    private HttpResponse<String> signInWith(Browser browser, Authenticator device) {
        var asked = question(browser, "/auth/passkey/options", null);
        return browser.post("/auth/passkey", body("ceremony", asked.path("ceremony").asString(),
                "credential", device.answer(asked.path("options"))));
    }

    @Test
    void signsInWithAPasskeyAlone() {
        var person = Person.join(this, "Kay");
        assertThat(ok(browser().get("/auth/config")).path("passkeys").asBoolean()).isTrue();
        var device = passkeyFor(person, "  My   laptop ");
        var held = ok(person.browser().get("/security/passkeys"));
        assertThat(held.path("available").asBoolean()).isTrue();
        assertThat(held.path("items").get(0).path("name").asString()).isEqualTo("My laptop");

        // Two-step verification is not asked for besides: the device has made sure of its user.
        twoStep(person);
        var browser = browser();
        device.counter = 2;
        assertThat(ok(signInWith(browser, device)).path("status").asString()).isEqualTo("signed_in");
        ok(browser.get("/auth/me"));
        assertThat(jdbc.queryForObject("SELECT auth_method FROM user_sessions WHERE user_id = ?"
                + " ORDER BY created_at DESC LIMIT 1", String.class, person.id())).isEqualTo("passkey");

        device.verifiesUser = false;
        device.counter = 3;
        refused(signInWith(browser(), device), 401, "invalid_credentials");
        device.verifiesUser = true;
        device.origin = "https://elsewhere.example.test";
        refused(signInWith(browser(), device), 401, "invalid_credentials");
        device.origin = ORIGIN;
        // A passkey that counts backwards may have been copied.
        device.counter = 1;
        var copied = signInWith(browser(), device);
        refused(copied, 401, "invalid_credentials");
        assertThat(copied.body()).contains("copied");
        // One the server never saw proves nothing.
        var asked = question(browser, "/security/passkeys/options", body("currentPassword", Person.PASSWORD));
        var stranger = new Authenticator();
        stranger.make(asked.path("options"));
        refused(signInWith(browser(), stranger), 401, "invalid_credentials");
    }

    @Test
    void takesTheSecondStepWithAPasskeyAndAnswersAQuestionOnce() {
        var person = Person.join(this, "Lu");
        var device = passkeyFor(person, "Phone");
        twoStep(person);
        var browser = browser();
        signIn(browser, person.email(), Person.PASSWORD);
        assertThat(ok(browser.get("/auth/mfa")).path("passkey").asBoolean()).isTrue();
        var asked = question(browser, "/auth/mfa/passkey/options", null);
        assertThat(asked.path("options").path("publicKey").path("allowCredentials").size()).isEqualTo(1);
        device.counter = 5;
        var answer = body("ceremony", asked.path("ceremony").asString(),
                "credential", device.answer(asked.path("options")));
        assertThat(ok(browser.post("/auth/mfa/passkey", answer)).path("status").asString()).isEqualTo("signed_in");

        var again = browser();
        signIn(again, person.email(), Person.PASSWORD);
        refused(again.post("/auth/mfa/passkey", answer), 410, "link_expired");
    }

    @Test
    void keepsAPasskeyThatIsTheOnlyWayIn() {
        var person = Person.join(this, "Oz");
        passkeyFor(person, "Key");
        var id = ok(person.browser().get("/security/passkeys")).path("items").get(0).path("id").asString();
        jdbc.update("DELETE FROM user_credentials WHERE user_id = ?", person.id());
        refused(delete(person.browser(), "/security/passkeys/" + id, body("currentPassword", "")), 409, "conflict");
        jdbc.update("INSERT INTO user_identities (id, user_id, provider, issuer, subject, email_verified)"
                + " VALUES (?, ?, 'google', 'https://issuer.example', ?, false)", UUID.randomUUID(), person.id(),
                person.id().toString());
        done(delete(person.browser(), "/security/passkeys/" + id, body("currentPassword", "")));
        refused(delete(person.browser(), "/security/identities/google", body("currentPassword", "")), 409, "conflict");
        assertThat(delete(person.browser(), "/security/identities/apple", body("currentPassword", "")).statusCode())
                .isEqualTo(404);
    }

    @Test
    void asksAnAccountWithoutAPasswordToHaveSignedInLately() {
        var person = Person.join(this, "Noor");
        jdbc.update("DELETE FROM user_credentials WHERE user_id = ?", person.id());
        ok(person.browser().post("/security/mfa/setup", body("currentPassword", "")));
        jdbc.update("UPDATE user_sessions SET created_at = now() - interval '11 minutes' WHERE user_id = ?",
                person.id());
        refused(person.browser().post("/security/mfa/setup", body("currentPassword", "")), 403,
                "reauthentication_required");
        // A first password can then be set only after signing in again.
        refused(person.browser().post("/profile/password", body("currentPassword", "", "newPassword", NEXT)), 403,
                "reauthentication_required");
    }

    @Test
    void connectsAProviderFromTheSecuritySettings() {
        var person = Person.join(this, "Ren");
        var browser = person.browser();
        var wrong = browser.post("/auth/oauth/google/link", body("next", "/settings/security",
                "currentPassword", "nope nope"));
        assertThat(wrong.statusCode()).isEqualTo(422);
        var url = ok(browser.post("/auth/oauth/google/link",
                body("next", "/settings/security", "currentPassword", Person.PASSWORD))).path("url").asString();
        assertThat(url).contains("state=");
        assertThat(browser.cookies).containsKey("oauth_binding");
    }

    @Test
    void closesAnAccountOnlyIfNobodyDependsOnIt() {
        samples.seed("sample password 123");
        var owner = browser();
        // The sample password is whichever the first seeding in this run chose; set it for this test.
        var ownerId = jdbc.queryForObject("SELECT id FROM users WHERE email = 'owner@example.com'", UUID.class);
        var other = Person.join(this, "Zed");
        jdbc.update("UPDATE user_credentials SET password_hash = (SELECT password_hash FROM user_credentials"
                + " WHERE user_id = ?) WHERE user_id = ?", other.id(), ownerId);
        ok(signIn(owner, "owner@example.com", Person.PASSWORD));
        var refused = owner.post("/profile/delete", body("currentPassword", Person.PASSWORD));
        refused(refused, 409, "conflict");
        assertThat(refused.body()).contains("Acme");
        refused(owner.post("/profile/deactivate", body("currentPassword", Person.PASSWORD)), 409, "conflict");

        done(other.browser().post("/profile/deactivate", body("currentPassword", Person.PASSWORD)));
        assertThat(other.browser().cookies).doesNotContainKey("__Secure-access_token");
        refused(signIn(browser(), other.email(), Person.PASSWORD), 403, "account_disabled");
    }

    @Test
    void deletesAnAccountAndForgetsWhoItWas() {
        var person = Person.join(this, "Del");
        passkeyFor(person, "Key");
        twoStep(person);
        done(person.browser().post("/profile/delete", body("currentPassword", Person.PASSWORD)));

        assertThat(signIn(browser(), person.email(), Person.PASSWORD).statusCode()).isEqualTo(401);
        for (var table : new String[] {"user_credentials", "user_passkeys", "user_security_settings",
                "mfa_recovery_codes", "user_sessions", "login_history", "email_verifications",
                "notification_deliveries"}) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE user_id = ?", Integer.class,
                    person.id())).as(table).isZero();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE id = ? AND email IS NULL"
                + " AND deleted_at IS NOT NULL", Integer.class, person.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT display_name FROM user_profiles WHERE user_id = ?", String.class,
                person.id())).isEqualTo("Deleted user");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teams WHERE owner_user_id = ? AND deleted_at IS NULL",
                Integer.class, person.id())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM team_members WHERE user_id = ? AND status <> 'removed'",
                Integer.class, person.id())).isZero();
        // The address is free again.
        Person.join(this, "Del");
    }
}
