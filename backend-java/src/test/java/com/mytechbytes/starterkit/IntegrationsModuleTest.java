package com.mytechbytes.starterkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import com.mytechbytes.starterkit.common.access.OpenToKeys;
import com.mytechbytes.starterkit.integration.outbound.OutboundGuard;
import com.mytechbytes.starterkit.integrations.webhooks.service.Signature;
import com.mytechbytes.starterkit.integrations.webhooks.service.WebhookSender;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;

/** API keys and webhooks: a key does exactly what it allows, and what leaves the server goes only where it may. */
class IntegrationsModuleTest extends IntegrationTest {

    private static final String MEMBER_ROLE = "SELECT id FROM roles WHERE key = 'member'";

    @Autowired
    private WebhookSender sender;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    private String body(Object... pairs) {
        var values = new LinkedHashMap<String, Object>();
        for (var i = 0; i < pairs.length; i += 2) {
            values.put((String) pairs[i], pairs[i + 1]);
        }
        return json.writeValueAsString(values);
    }

    private static HttpResponse<String> call(Person person, String method, String path, String body) {
        return person.browser().send(method, "/api/v1" + path, body);
    }

    private JsonNode answer(int status, HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        return response.body().startsWith("{") ? body(response) : null;
    }

    private String team(Person owner) {
        return answer(201, call(owner, "POST", "/teams", body("name", "Wired " + UUID.randomUUID())))
                .path("id").asString();
    }

    private String key(Person owner, String team, int rate, String... permissions) {
        return answer(201, call(owner, "POST", "/teams/" + team + "/api-keys", body("name", "Robot", "permissions",
                List.of(permissions), "expiresInDays", 30, "ratePerMinute", rate, "currentPassword", Person.PASSWORD)))
                .path("secret").asString();
    }

    /** A program: no cookies, no origin, only the key. */
    private HttpResponse<String> program(String key, String method, String path, String body)
            throws IOException, InterruptedException {
        var headers = new ArrayList<>(List.of("Authorization", "Bearer " + key));
        if (body != null) {
            headers.addAll(List.of("Content-Type", "application/json"));
        }
        return send(method, "/api/v1" + path, body, headers.toArray(String[]::new));
    }

    @BeforeEach
    void onlyWhereItIs() {
        needs("integrations");
    }

    @Test
    void aKeyDoesExactlyWhatItAllows() throws Exception {
        var owner = Person.join(this, "Keymaker");
        var team = team(owner);
        var other = team(Person.join(this, "Elsewhere"));
        var secret = key(owner, team, 0, "team:members.member.read", "team:members.member.invite",
                "team:authorization.role.read");
        var narrow = key(owner, team, 0, "team:members.member.read", "team:members.member.invite");
        var at = "/teams/" + team;

        // Every key can see its own team.
        answer(200, program(secret, "GET", at, null));
        answer(200, program(secret, "GET", at + "/members", null));
        var role = jdbc.queryForObject(MEMBER_ROLE, UUID.class);
        var invited = "by-key-" + UUID.randomUUID() + "@example.com";
        var invitation = body("email", invited, "roleId", role, "expiresInDays", 7);
        // A role that does more than the key may is not the key's to give, whatever its maker holds.
        answer(422, program(narrow, "POST", at + "/invitations", invitation));
        answer(403, program(narrow, "GET", at + "/roles", null));
        answer(201, program(secret, "POST", at + "/invitations", invitation));
        // What it was not given, it cannot do; another team is as unknown as to a stranger.
        answer(403, program(secret, "PATCH", at, body("name", "Mine now", "invitationDays", 7)));
        answer(403, program(secret, "DELETE", at + "/members/" + UUID.randomUUID(), null));
        answer(404, program(secret, "GET", "/teams/" + other, null));
        // The audit log names the maker and the key.
        assertThat(jdbc.queryForObject("SELECT metadata ->> 'apiKeyName' FROM audit_logs WHERE action = "
                + "'team.member_invited' AND team_id = CAST(? AS uuid)", String.class, team)).isEqualTo("Robot");
        answer(401, program("sk_nonsense", "GET", at, null));
        // A key beside cookies is judged by the key alone.
        var both = owner.browser().send("GET", "/api/v1" + at + "/roles", null, "Authorization", "Bearer " + narrow);
        answer(403, both);

        var listed = answer(200, call(owner, "GET", at + "/api-keys", null));
        assertThat(listed.path("items").get(0).path("status").asString()).isEqualTo("active");
        assertThat(listed.toString()).doesNotContain(secret);
        // The newest is listed first: the one to revoke was made before the other.
        var id = listed.path("items").get(1).path("id").asString();
        answer(204, call(owner, "DELETE", at + "/api-keys/" + id, null));
        answer(200, program(narrow, "GET", at, null));
        answer(401, program(secret, "GET", at, null));
    }

    @Test
    void everyOtherAddressRefusesAKeyWhateverItHolds() throws Exception {
        var owner = Person.join(this, "Allowed");
        var team = team(owner);
        var secret = key(owner, team, 1000, "team:teams.team.read", "team:teams.team.update",
                "team:members.member.read", "team:members.member.update", "team:members.member.remove");
        var open = new ArrayList<String>();
        var refused = new ArrayList<String>();
        mappings.getHandlerMethods().forEach((mapping, handler) -> {
            for (var method : mapping.getMethodsCondition().getMethods()) {
                for (var path : mapping.getPathPatternsCondition().getPatternValues()) {
                    var address = method + " " + path;
                    (handler.getMethodAnnotation(OpenToKeys.class) != null ? open : refused).add(address);
                }
            }
        });
        // Exactly these take a key; billing's join them with billing.
        assertThat(open).allMatch(address -> address.contains("/api/v1/teams/{teamId}"));
        assertThat(open).noneMatch(address -> address.contains("api-keys") || address.contains("webhooks")
                || address.startsWith("DELETE /api/v1/teams/{teamId} ") || address.contains("/archive")
                || address.contains("/owner") || address.startsWith("POST /api/v1/teams/{teamId}/roles"));
        for (var address : refused) {
            var method = address.split(" ")[0];
            var path = address.split(" ")[1].replace("{teamId}", team).replaceAll("\\{[^}]+}",
                    UUID.randomUUID().toString());
            if (!path.startsWith("/api/") || path.contains("/notifications/stream") || path.endsWith("/openapi.yaml")
                    || path.endsWith("/features") && !path.contains("/teams/") || path.endsWith("/maintenance")
                    && !path.contains("/admin/") || path.contains("/i18n/") && !path.contains("/admin/")
                    || path.endsWith("/errors") || path.endsWith("/support/end") || path.endsWith("/auth/refresh")
                    || path.endsWith("/auth/logout")) {
                continue; // addresses that answer anyone alike, or work on cookies alone
            }
            var response = program(secret, method, path.substring("/api/v1".length()),
                    method.equals("GET") || method.equals("DELETE") ? null : "{}");
            assertThat(response.statusCode()).as(address + " " + response.body()).isIn(403, 404, 405, 415);
        }
    }

    @Test
    void aKeyDoesNoMoreThanItsMakerStillCan() throws Exception {
        var owner = Person.join(this, "Fading");
        var team = team(owner);
        var secret = key(owner, team, 0, "team:members.member.read");
        jdbc.update("UPDATE team_members SET status = 'suspended', suspended_at = now() WHERE team_id = "
                + "CAST(? AS uuid) AND user_id = ?", team, owner.id());
        answer(401, program(secret, "GET", "/teams/" + team, null));
        jdbc.update("UPDATE team_members SET status = 'active', suspended_at = NULL WHERE team_id = "
                + "CAST(? AS uuid) AND user_id = ?", team, owner.id());
        answer(200, program(secret, "GET", "/teams/" + team, null));
        var slow = key(owner, team, 2, "team:members.member.read");
        answer(200, program(slow, "GET", "/teams/" + team, null));
        answer(200, program(slow, "GET", "/teams/" + team, null));
        answer(429, program(slow, "GET", "/teams/" + team, null));
        answer(422, call(owner, "POST", "/teams/" + team + "/api-keys", body("name", "Too much", "permissions",
                List.of("team:teams.ownership.update"), "expiresInDays", 30, "currentPassword", Person.PASSWORD)));
    }

    @Test
    void eventsAreSignedAndSentWhereTheTeamChose() throws Exception {
        var received = new CopyOnWriteArrayList<Map<String, String>>();
        var status = new AtomicInteger(500);
        var receiver = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        receiver.createContext("/", exchange -> {
            received.add(Map.of("signature", exchange.getRequestHeaders().getFirst("Webhook-Signature"), "event",
                    exchange.getRequestHeaders().getFirst("Webhook-Event"), "body",
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            exchange.sendResponseHeaders(status.get(), -1);
            exchange.close();
        });
        receiver.start();
        try {
            var owner = Person.join(this, "Sender");
            var team = team(owner);
            var at = "/teams/" + team + "/webhooks";
            var address = "http://127.0.0.1:" + receiver.getAddress().getPort() + "/hooks/secret-path";
            var secret = answer(201, call(owner, "POST", at, body("url", address, "events",
                    List.of("team.updated"), "currentPassword", Person.PASSWORD))).path("secret").asString();
            answer(200, call(owner, "PATCH", "/teams/" + team, body("name", "Renamed", "invitationDays", 7)));
            sender.sendDue();
            var first = received.getFirst();
            assertThat(first.get("event")).isEqualTo("team.updated");
            // The name given is not passed on.
            assertThat(first.get("body")).doesNotContain("Renamed").contains("\"team.updated\"");
            var seconds = Long.parseLong(first.get("signature").split("[=,]")[1]);
            assertThat(first.get("signature")).isEqualTo(Signature.of(secret, Instant.ofEpochSecond(seconds),
                    first.get("body").getBytes(StandardCharsets.UTF_8)));
            var id = answer(200, call(owner, "GET", at, null)).path("items").get(0).path("id").asString();
            var sent = answer(200, call(owner, "GET", at + "/" + id + "/deliveries", null)).path("items").get(0);
            assertThat(sent.path("status").asString()).isEqualTo("pending");
            assertThat(sent.path("responseStatus").asInt()).isEqualTo(500);
            status.set(204);
            jdbc.update("UPDATE webhook_deliveries SET next_attempt_at = now()");
            sender.sendDue();
            assertThat(answer(200, call(owner, "GET", at + "/" + id + "/deliveries", null)).path("items").get(0)
                    .path("status").asString()).isEqualTo("sent");
            answer(202, call(owner, "POST", at + "/" + id + "/test", null));
            sender.sendDue();
            assertThat(received.getLast().get("event")).isEqualTo("webhook.ping");
            // Whoever set it up leaves: nothing more is sent.
            jdbc.update("UPDATE team_members SET status = 'suspended', suspended_at = now() WHERE team_id = "
                    + "CAST(? AS uuid) AND user_id = ?", team, owner.id());
            var before = received.size();
            jdbc.update("UPDATE webhook_deliveries SET status = 'pending', next_attempt_at = now() "
                    + "WHERE webhook_id = CAST(? AS uuid)", id);
            sender.sendDue();
            assertThat(received).hasSize(before);
        } finally {
            receiver.stop(0);
        }
    }

    @Test
    void signsAsTheGuideTellsReceiversToCheck() {
        var body = "{\"id\":\"019b7a1c-0000-7000-8000-000000000000\",\"type\":\"webhook.ping\"}";
        assertThat(Signature.of("whsec_example", Instant.ofEpochSecond(1767225600),
                body.getBytes(StandardCharsets.UTF_8))).isEqualTo(
                "t=1767225600,v1=b5f214a8d6b8a4c5992cfd8af5a64b6869c7bd925191c13d0fe487f1b311459f");
    }

    @Test
    void nothingIsSentIntoThePrivateNetwork() throws Exception {
        var guard = new OutboundGuard(false);
        for (var address : List.of("http://example.com/", "https://user:secret@example.com/",
                "https://localhost/", "https://app.localhost/", "https://127.0.0.1/", "https://10.1.2.3/",
                "https://192.168.0.9/", "https://169.254.169.254/latest", "https://100.64.0.1/", "https://[::1]/",
                "https://[fd00::1]/", "https://[::ffff:127.0.0.1]/", "https://0.0.0.0/", "ftp://example.com/",
                "https://example.com/#part")) {
            assertThatThrownBy(() -> guard.check(address)).as(address).isInstanceOf(OutboundGuard.Refused.class);
        }
        assertThat(guard.check("https://hooks.example.com/in?x=1").getHost()).isEqualTo("hooks.example.com");
        // A name is judged again when it is connected to, so that it cannot be pointed inwards afterwards.
        assertThatThrownBy(() -> guard.post(java.net.URI.create("https://localhost.localdomain./"), Map.of(),
                new byte[0])).isInstanceOfAny(OutboundGuard.Refused.class, IOException.class);
    }

    @Test
    void switchedOffIntegrationsAnswerNothing() throws Exception {
        var admin = Person.join(this, "Switcher");
        jdbc.update("UPDATE user_roles SET role_id = (SELECT id FROM roles WHERE key = 'super_admin') "
                + "WHERE user_id = ?", admin.id());
        var owner = Person.join(this, "Offline");
        var team = team(owner);
        var secret = key(owner, team, 0);
        try {
            answer(200, call(admin, "PATCH", "/admin/features/integrations", body("enabled", false)));
            answer(403, program(secret, "GET", "/teams/" + team, null));
            answer(403, call(owner, "GET", "/teams/" + team + "/api-keys", null));
            answer(403, call(owner, "GET", "/teams/" + team + "/webhooks", null));
        } finally {
            answer(200, call(admin, "PATCH", "/admin/features/integrations", body("enabled", true)));
        }
    }
}
