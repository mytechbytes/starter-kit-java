package com.mytechbytes.starterkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Search: each finds only what they could open. */
class SearchModuleTest extends IntegrationTest {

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
        return response.body().isEmpty() || !response.body().startsWith("{") ? null : body(response);
    }

    private JsonNode ok(HttpResponse<String> response) {
        return answer(200, response);
    }

    private UUID role(String key) {
        return jdbc.queryForObject("SELECT id FROM roles WHERE key = ?", UUID.class, key);
    }

    private void give(UUID user, String key) {
        jdbc.update("UPDATE user_roles SET role_id = ? WHERE user_id = ?", role(key), user);
    }

    private Person administrator(String name) {
        var person = Person.join(this, name);
        give(person.id(), "super_admin");
        return person;
    }

    @BeforeEach
    void onlyWhereItIs() {
        needs("search");
    }

    @Test
    void searchShowsOnlyWhatOneCouldOpen() {
        var admin = administrator("Seeker");
        var word = "Zebra" + UUID.randomUUID().toString().substring(0, 6);
        var owner = Person.join(this, word + "own");
        var stranger = Person.join(this, word + "far");
        var team = answer(201, post(owner, "/teams", body("name", word + " Works"))).path("id").asString();
        var mine = ok(get(owner, "/search?q=" + word));
        assertThat(mine.path("teams").toString()).contains(team);
        assertThat(mine.path("people").toString()).doesNotContain(stranger.id().toString());
        var all = ok(get(admin, "/search?q=" + word));
        assertThat(all.path("people").toString()).contains(stranger.id().toString(), owner.id().toString());
        assertThat(all.path("teams").get(0).path("administration").asBoolean()).isTrue();
        assertThat(ok(get(stranger, "/search?q=" + word + "%20Works")).path("teams").size()).isZero();
        assertThat(ok(get(owner, "/search?q=z")).path("people").size()).isZero();
    }
}
