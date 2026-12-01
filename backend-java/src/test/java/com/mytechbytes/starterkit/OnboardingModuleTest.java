package com.mytechbytes.starterkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** The getting-started checklists. */
class OnboardingModuleTest extends IntegrationTest {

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

    @BeforeEach
    void onlyWhereItIs() {
        needs("onboarding");
    }

    @Test
    void checklistsFollowWhatIsDoneAndCanBePutAway() {
        var person = Person.join(this, "Newcomer");
        var mine = ok(get(person, "/onboarding"));
        var steps = new ArrayList<String>();
        mine.path("steps").forEach(step -> steps.add(step.path("key").asString() + step.path("done").asBoolean()));
        assertThat(steps).containsExactly("profilefalse", "protectfalse", "teamfalse");
        var team = answer(201, post(person, "/teams", body("name", "Fresh " + person.id()))).path("id").asString();
        assertThat(ok(get(person, "/onboarding")).path("steps").get(2).path("done").asBoolean()).isTrue();
        assertThat(ok(get(person, "/teams/" + team + "/onboarding")).path("steps").size()).isEqualTo(3);
        answer(204, post(person, "/onboarding/dismiss", null));
        answer(204, post(person, "/onboarding/dismiss", null));
        answer(204, post(person, "/teams/" + team + "/onboarding/dismiss", null));
        assertThat(ok(get(person, "/onboarding")).path("dismissed").asBoolean()).isTrue();
        assertThat(ok(get(person, "/teams/" + team + "/onboarding")).path("dismissed").asBoolean()).isTrue();
        var export = get(person, "/profile/export");
        assertThat(export.body()).contains("hiddenChecklists", "hiddenAt");
    }
}
