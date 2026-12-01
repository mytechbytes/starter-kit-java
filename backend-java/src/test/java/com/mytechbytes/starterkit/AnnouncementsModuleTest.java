package com.mytechbytes.starterkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Announcements: written by administrators, shown to those they are for until put away. */
class AnnouncementsModuleTest extends IntegrationTest {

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

    private UUID role(String key) {
        return jdbc.queryForObject("SELECT id FROM roles WHERE key = ?", UUID.class, key);
    }

    private Person with(String name, String roleKey) {
        var person = Person.join(this, name);
        jdbc.update("UPDATE user_roles SET role_id = ? WHERE user_id = ?", role(roleKey), person.id());
        return person;
    }

    @BeforeEach
    void onlyWhereTheyAre() {
        needs("announcements");
    }

    @Test
    void announcementsReachThoseTheyAreForUntilPutAway() {
        var admin = with("Herald", "administrator");
        var plain = Person.join(this, "Reader");
        var title = "News " + UUID.randomUUID();
        answer(422, post(admin, "/admin/announcements", body("level", "loud", "texts", Map.of())));
        answer(201, post(admin, "/admin/announcements", body("level", "info", "texts",
                Map.of("en", Map.of("title", title, "body", "Something happened.")))));
        answer(201, post(admin, "/admin/announcements", body("level", "warning", "roleId", role("administrator"),
                "texts", Map.of("en", Map.of("title", "Admins " + title, "body", "For some.")))));
        var mine = ok(get(plain, "/announcements")).path("items");
        assertThat(mine.toString()).contains(title).doesNotContain("Admins " + title);
        assertThat(ok(get(admin, "/announcements")).path("items").toString()).contains("Admins " + title);
        var id = "";
        for (var item : mine) {
            if (item.path("texts").path("en").path("title").asString().equals(title)) {
                id = item.path("id").asString();
            }
        }
        answer(204, post(plain, "/announcements/" + id + "/dismiss", null));
        assertThat(ok(get(plain, "/announcements")).path("items").toString()).doesNotContain(title);
        assertThat(ok(get(admin, "/admin/announcements?pageSize=100")).path("items").toString()).contains(title);
        answer(204, call(admin, "PUT", "/admin/announcements/" + id, body("level", "warning", "texts",
                Map.of("en", Map.of("title", title, "body", "It changed.")))));
        answer(204, call(admin, "DELETE", "/admin/announcements/" + id, null));
        answer(404, post(plain, "/announcements/" + id + "/dismiss", null));
    }
}
