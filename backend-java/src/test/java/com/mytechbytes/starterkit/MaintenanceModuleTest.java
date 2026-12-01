package com.mytechbytes.starterkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Maintenance mode: changes are refused to those who may not make them, and everyone is told. */
class MaintenanceModuleTest extends IntegrationTest {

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

    private static HttpResponse<String> get(Person person, String path) {
        return call(person, "GET", path, null);
    }

    private static HttpResponse<String> post(Person person, String path, String body) {
        return call(person, "POST", path, body);
    }

    private JsonNode answer(int status, HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        return response.body().startsWith("{") ? body(response) : null;
    }

    private JsonNode ok(HttpResponse<String> response) {
        return answer(200, response);
    }

    private void refused(int status, String code, HttpResponse<String> response) {
        answer(status, response);
        assertThat(errorCode(response)).isEqualTo(code);
    }

    private UUID role(String key) {
        return jdbc.queryForObject("SELECT id FROM roles WHERE key = ?", UUID.class, key);
    }

    private Person with(String name, String roleKey) {
        var person = Person.join(this, name);
        jdbc.update("UPDATE user_roles SET role_id = ? WHERE user_id = ?", role(roleKey), person.id());
        return person;
    }

    @BeforeEach
    void onlyWhereItIs() {
        needs("maintenance");
    }

    @Test
    void maintenanceStopsChangesButNotLookingOrSigningIn() {
        var admin = with("Keeper", "administrator");
        var plain = Person.join(this, "Waiting");
        var visitor = new Browser(port, ORIGIN);
        var later = Instant.now().plus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS).toString();
        answer(422, call(admin, "PUT", "/admin/maintenance",
                body("enabled", true, "messages", Map.of("xx", "no"), "expectedEnd", null)));
        assertThat(ok(visitor.get("/maintenance")).path("enabled").asBoolean()).isFalse();
        try {
            ok(call(admin, "PUT", "/admin/maintenance",
                    body("enabled", true, "messages", Map.of("en", "Back soon."), "expectedEnd", later)));
            var told = ok(visitor.get("/maintenance"));
            assertThat(told.path("messages").path("en").asString()).isEqualTo("Back soon.");
            assertThat(told.path("expectedEnd").asString()).isEqualTo(later);
            ok(get(plain, "/profile"));
            refused(503, "maintenance", post(plain, "/teams", body("name", "Not now")));
            refused(503, "maintenance", visitor.post("/auth/register", body("firstName", "A", "lastName", "B",
                    "email", UUID.randomUUID() + "@example.com", "password", Person.PASSWORD, "acceptTerms", true)));
            refused(503, "maintenance", visitor.post("/auth/password/forgot", body("email", plain.email())));
            ok(visitor.post("/auth/login", body("email", plain.email(), "password", Person.PASSWORD)));
            answer(204, visitor.post("/auth/logout", null));
            // Those allowed to keep working do.
            answer(201, post(admin, "/teams", body("name", "Works " + admin.id())));
        } finally {
            ok(call(admin, "PUT", "/admin/maintenance", body("enabled", false, "messages", Map.of())));
        }
        answer(201, post(plain, "/teams", body("name", "Now " + plain.id())));
        assertThat(ok(get(admin, "/admin/maintenance")).path("updatedBy").asString()).isEqualTo("Keeper Park");
    }
}
