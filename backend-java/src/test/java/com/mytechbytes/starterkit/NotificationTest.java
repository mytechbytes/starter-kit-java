package com.mytechbytes.starterkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import com.mytechbytes.starterkit.command.SampleData;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.JsonNode;

/** The notification centre, what people choose, the live stream, browsers and the wording of messages. */
class NotificationTest extends IntegrationTest {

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

    private JsonNode expect(int status, HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        return response.body().isEmpty() ? null : body(response);
    }

    private JsonNode ok(HttpResponse<String> response) {
        return expect(200, response);
    }

    private long unread(Person person) {
        return ok(person.browser().get("/notifications/summary")).path("unread").asLong();
    }

    @Test
    void listsReadsPutsAwayAndDeletes() {
        var person = Person.join(this, "Nia");
        var browser = person.browser();
        var inbox = ok(browser.get("/notifications"));
        assertThat(inbox.path("total").asInt()).isEqualTo(1);
        var id = inbox.path("items").get(0).path("id").asString();
        assertThat(inbox.path("items").get(0).path("category").asString()).isEqualTo("account");
        assertThat(unread(person)).isEqualTo(1);

        var other = Person.join(this, "Oto");
        // Another's notification is passed over.
        assertThat(ok(other.browser().post("/notifications/read", body("ids", List.of(id)))).path("changed").asInt())
                .isZero();
        assertThat(ok(browser.post("/notifications/read", body("ids", List.of(id)))).path("changed").asInt())
                .isEqualTo(1);
        assertThat(unread(person)).isZero();
        ok(browser.post("/notifications/unread", body("ids", List.of(id))));
        assertThat(ok(browser.post("/notifications/read-all", null)).path("changed").asInt()).isEqualTo(1);
        ok(browser.post("/notifications/archive", body("ids", List.of(id))));
        assertThat(ok(browser.get("/notifications")).path("total").asInt()).isZero();
        assertThat(ok(browser.get("/notifications?status=archived&q=welcome")).path("total").asInt()).isEqualTo(1);
        ok(browser.post("/notifications/restore", body("ids", List.of(id))));
        ok(browser.post("/notifications/delete", body("ids", List.of(id))));
        assertThat(ok(browser.get("/notifications?status=all")).path("total").asInt()).isZero();
        expect(422, browser.get("/notifications?status=lost"));
        expect(422, browser.get("/notifications?category=nothing"));
        expect(422, browser.post("/notifications/read", body("ids", List.of())));
    }

    @Test
    void sendsOnlyWhatIsWantedAndSecurityAlways() {
        var person = Person.join(this, "Pri");
        var browser = person.browser();
        var choices = ok(browser.get("/notifications/preferences")).path("categories");
        var security = choices.get(0);
        assertThat(security.path("key").asString()).isEqualTo("security");
        assertThat(security.path("channels").get(0).path("locked").asBoolean()).isTrue();

        expect(422, browser.send("PUT", "/api/v1/notifications/preferences",
                body("changes", List.of(Map.of("category", "security", "channel", "email", "enabled", false)))));
        ok(browser.send("PUT", "/api/v1/notifications/preferences",
                body("changes", List.of(Map.of("category", "team", "channel", "email", "enabled", false)))));

        var owner = Person.join(this, "Own");
        mailbox.clear();
        var team = expect(201, owner.browser().post("/teams", body("name", "Quiet"))).path("id").asString();
        expect(201, owner.browser().post("/teams/" + team + "/invitations", body("email", person.email())));
        // The link must arrive; the news that it has can be turned off.
        var messages = mailbox.to(dispatcher, person.email());
        assertThat(messages).hasSize(1);
        assertThat(ok(browser.get("/notifications?category=team")).path("total").asInt()).isEqualTo(1);
    }

    @Test
    void saysOverAStreamThatSomethingChangedUntilTheSignInEnds() throws Exception {
        var person = Person.join(this, "Liv");
        var lines = new LinkedBlockingQueue<String>();
        var cookies = person.browser().cookies.entrySet().stream().map(c -> c.getKey() + "=" + c.getValue())
                .collect(Collectors.joining("; "));
        try (var client = HttpClient.newHttpClient()) {
            var response = client.send(HttpRequest.newBuilder(
                    URI.create("http://127.0.0.1:" + port + "/api/v1/notifications/stream"))
                    .header("Cookie", cookies).timeout(Duration.ofSeconds(30)).build(),
                    HttpResponse.BodyHandlers.ofInputStream());
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.headers().firstValue("Content-Type").orElse("")).startsWith("text/event-stream");
            assertThat(response.headers().firstValue("X-Accel-Buffering")).hasValue("no");
            var reader = Thread.ofVirtual().start(() -> {
                try (var in = new BufferedReader(
                        new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                    for (var line = in.readLine(); line != null; line = in.readLine()) {
                        lines.add(line);
                    }
                    lines.add("[closed]");
                } catch (IOException e) {
                    lines.add("[closed]");
                }
            });
            await(lines, "event:ready");
            // The listener on Redis starts as the application does; give a change until it is heard.
            var heard = false;
            for (var i = 0; i < 20 && !heard; i++) {
                person.browser().post("/notifications/read-all", null);
                jdbc.update("UPDATE notifications SET read_at = NULL WHERE user_id = ?", person.id());
                heard = await(lines, "event:changed", Duration.ofMillis(500));
            }
            try {
                assertThat(heard).isTrue();
                expect(204, person.browser().post("/auth/logout", null));
                await(lines, "[closed]");
                reader.join(Duration.ofSeconds(5));
            } finally {
                // A stream still open would otherwise be waited for.
                client.shutdownNow();
            }
        }
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void takesAScreenThatLeavesWithoutAWordForNoFault(CapturedOutput output) throws Exception {
        var person = Person.join(this, "Gon");
        var cookies = person.browser().cookies.entrySet().stream().map(c -> c.getKey() + "=" + c.getValue())
                .collect(Collectors.joining("; "));
        // More than a person may hold open at once: each that was left has to be let go, or the later ones are refused.
        for (var i = 0; i < 25; i++) {
            try (var socket = new Socket(InetAddress.getLoopbackAddress(), port)) {
                socket.getOutputStream().write(("GET /api/v1/notifications/stream HTTP/1.1\r\nHost: 127.0.0.1\r\n"
                        + "Cookie: " + cookies + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                var in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                var line = in.readLine();
                while (line != null && !line.equals("event:ready")) {
                    line = in.readLine();
                }
                assertThat(line).isEqualTo("event:ready");
                // Gone at once, as when a connection is lost: the next thing written finds nobody.
                socket.setSoLinger(true, 0);
            }
            // Long enough for a heartbeat to find the connection gone.
            Thread.sleep(300);
        }
        // Time for several heartbeats, which are quick in tests.
        Thread.sleep(1500);
        assertThat(output.getAll()).doesNotContain("declares no rule of access").doesNotContain("\"level\":\"ERROR\"");
    }

    private static boolean await(BlockingQueue<String> lines, String wanted, Duration time)
            throws InterruptedException {
        var end = System.nanoTime() + time.toNanos();
        while (System.nanoTime() < end) {
            var line = lines.poll(50, TimeUnit.MILLISECONDS);
            if (wanted.equals(line)) {
                return true;
            }
        }
        return false;
    }

    private static void await(BlockingQueue<String> lines, String wanted) throws InterruptedException {
        assertThat(await(lines, wanted, Duration.ofSeconds(10))).as(wanted).isTrue();
    }

    @Test
    void pushesToABrowserForAsLongAsItsSignInLasts() throws Exception {
        var person = Person.join(this, "Pus");
        var received = new LinkedBlockingQueue<String>();
        var answer = new java.util.concurrent.atomic.AtomicInteger(201);
        var service = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        service.createContext("/", exchange -> {
            var sealed = exchange.getRequestBody().readAllBytes();
            received.add(exchange.getRequestHeaders().getFirst("Authorization") + "|"
                    + exchange.getRequestHeaders().getFirst("Content-Encoding") + "|" + sealed.length);
            exchange.sendResponseHeaders(answer.get(), -1);
            exchange.close();
        });
        service.start();
        try {
            var generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            var point = ((ECPublicKey) generator.generateKeyPair().getPublic()).getW();
            var key = new byte[65];
            key[0] = 4;
            copy(point.getAffineX().toByteArray(), key, 1);
            copy(point.getAffineY().toByteArray(), key, 33);
            var text = Base64.getUrlEncoder().withoutPadding();
            var address = "http://127.0.0.1:" + service.getAddress().getPort() + "/send/secret-address";
            var subscription = body("endpoint", address, "p256dh", text.encodeToString(key), "auth",
                    text.encodeToString(new byte[16]));

            var browser = person.browser();
            var state = ok(browser.get("/notifications/push"));
            assertThat(state.path("available").asBoolean()).isTrue();
            assertThat(state.path("publicKey").asString()).hasSizeGreaterThan(80);
            expect(422, browser.post("/notifications/push/devices",
                    body("endpoint", "ftp://example.com/x", "p256dh", "AAAA", "auth", "AAAA")));
            assertThat(ok(browser.post("/notifications/push/refresh", subscription)).path("registered").asBoolean())
                    .isFalse();
            expect(204, browser.post("/notifications/push/devices", subscription));
            var devices = ok(browser.get("/notifications/push")).path("devices");
            assertThat(devices.get(0).path("current").asBoolean()).isTrue();
            assertThat(devices.get(0).path("name").asString()).contains("Chrome");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM push_subscriptions WHERE user_id = ?"
                    + " AND position(convert_to('secret-address', 'UTF8') IN subscription) = 0", Integer.class,
                    person.id())).isEqualTo(1);

            expect(204, browser.post("/profile/password",
                    body("currentPassword", Person.PASSWORD, "newPassword", "a second long password")));
            mailbox.to(dispatcher, person.email());
            var pushed = received.poll(10, TimeUnit.SECONDS);
            assertThat(pushed).startsWith("vapid t=").contains(", k=").contains("|aes128gcm|");

            // A browser its service no longer knows is forgotten.
            answer.set(410);
            expect(204, browser.post("/profile/password", body("currentPassword", "a second long password",
                    "newPassword", Person.PASSWORD)));
            mailbox.to(dispatcher, person.email());
            assertThat(received.poll(10, TimeUnit.SECONDS)).isNotNull();
            assertThat(ok(browser.get("/notifications/push")).path("devices").size()).isZero();

            // After signing out nothing more goes to a browser.
            answer.set(201);
            expect(204, browser.post("/notifications/push/devices", subscription));
            expect(204, browser.post("/auth/logout", null));
            var again = new Browser(port, ORIGIN);
            ok(again.post("/auth/login", body("email", person.email(), "password", Person.PASSWORD)));
            expect(204, again.post("/profile/password",
                    body("currentPassword", Person.PASSWORD, "newPassword", "a third long password")));
            mailbox.to(dispatcher, person.email());
            assertThat(received.poll(500, TimeUnit.MILLISECONDS)).isNull();
            var held = ok(again.get("/notifications/push")).path("devices");
            assertThat(held.size()).isZero();
        } finally {
            service.stop(0);
        }
    }

    private static void copy(byte[] value, byte[] into, int at) {
        var length = Math.min(value.length, 32);
        System.arraycopy(value, value.length - length, into, at + 32 - length, length);
    }

    @Test
    void letsAdministratorsRewordMessagesSafely() {
        samples.seed("sample password 123");
        var owner = Person.join(this, "Tex");
        expect(403, owner.browser().get("/admin/notification-templates"));
        jdbc.update("UPDATE user_roles SET role_id = (SELECT id FROM roles WHERE key = 'super_admin')"
                + " WHERE user_id = ?", owner.id());
        var browser = owner.browser();
        var base = "/api/v1/admin/notification-templates/team.member_removed/email";
        assertThat(ok(browser.get("/admin/notification-templates")).path("items").size()).isGreaterThan(30);
        expect(422, browser.send("PUT", base, body("subject", "Gone", "body", "{{if .Team}}x{{end}}")));
        expect(422, browser.send("PUT", base, body("subject", "Gone", "body", "From {{.Password}}")));
        var preview = ok(browser.send("POST", base + "/preview",
                body("subject", "Bye {{.Name}}", "body", "You left {{.Team}}. {{.Link}}")));
        assertThat(preview.path("subject").asString()).startsWith("Bye ").doesNotContain("{{");
        try {
            var saved = ok(browser.send("PUT", base,
                    body("subject", "Bye", "body", "You are out of {{.Team}}. {{.Link}}")));
            assertThat(saved.path("changed").asBoolean()).isTrue();
            assertThat(saved.path("builtIn").path("subject").asString()).isNotEqualTo("Bye");

            var member = Person.join(this, "Mem");
            var team = expect(201, browser.post("/teams", body("name", "Worded"))).path("id").asString();
            expect(201, browser.post("/teams/" + team + "/invitations", body("email", member.email())));
            var token = mailbox.find(dispatcher, member.email(), "#token=([A-Za-z0-9_-]+)");
            ok(member.browser().post("/team-invitations/accept", body("token", token)));
            var id = jdbc.queryForObject("SELECT id FROM team_members WHERE team_id = ?::uuid AND user_id = ?",
                    String.class, team, member.id());
            mailbox.clear();
            expect(204, browser.send("DELETE", "/api/v1/teams/" + team + "/members/" + id, null));
            assertThat(mailbox.to(dispatcher, member.email())).anyMatch(m -> m.subject().equals("Bye")
                    && m.text().startsWith("You are out of Worded."));
        } finally {
            var reset = ok(browser.send("DELETE", base, null));
            assertThat(reset.path("changed").asBoolean()).isFalse();
        }
    }
}
