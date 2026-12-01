package com.mytechbytes.starterkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Viewing the application as someone, and what was deleted. */
class SupportTest extends IntegrationTest {

    private static final String LINK = "#token=([A-Za-z0-9_-]+)";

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

    @Test
    void viewingSomeoneShowsWhatTheySeeAndChangesNothing() {
        var viewer = with("Viewer", "super_admin");
        var helper = with("Lesser", "administrator");
        var other = with("Equal", "super_admin");
        var target = Person.join(this, "Target");
        var team = answer(201, post(target, "/teams", body("name", "Seen " + target.id()))).path("id").asString();
        var path = "/admin/users/" + target.id() + "/view";
        var why = body("reason", "They cannot find a team", "currentPassword", Person.PASSWORD);
        answer(403, post(helper, path, why));
        answer(403, post(viewer, "/admin/users/" + other.id() + "/view", why));
        answer(403, post(viewer, "/admin/users/" + viewer.id() + "/view", why));
        answer(422, post(viewer, path, body("reason", "x", "currentPassword", Person.PASSWORD)));
        answer(422, post(viewer, path, body("reason", "They asked for help", "currentPassword", "wrong one here")));
        assertThat(ok(get(viewer, "/admin/users/" + target.id())).path("viewable").asBoolean()).isTrue();

        answer(204, post(viewer, path, why));
        var seen = ok(get(viewer, "/auth/me"));
        assertThat(seen.path("user").path("id").asString()).isEqualTo(target.id().toString());
        assertThat(seen.path("support").path("byName").asString()).isEqualTo("Viewer Park");
        ok(get(viewer, "/teams/" + team));
        answer(403, get(viewer, "/admin/users"));
        refused(403, "view_only", post(viewer, "/teams", body("name", "Not mine")));
        refused(403, "view_only", call(viewer, "DELETE", "/teams/" + team, body()));
        refused(403, "view_only", get(viewer, "/profile/export"));
        refused(403, "view_only", post(viewer, "/notifications/read-all", null));
        ok(post(viewer, "/teams/" + team + "/switch", null));
        // The view is not among the person's sign-ins, and they are told of it.
        assertThat(ok(get(target, "/security/sessions")).path("items").size()).isEqualTo(1);
        assertThat(mailbox.to(dispatcher, target.email())).anyMatch(m -> m.text().contains("They cannot find a team"));
        answer(204, post(viewer, "/support/end", null));
        assertThat(ok(get(viewer, "/auth/me")).path("user").path("id").asString())
                .isEqualTo(viewer.id().toString());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE action = 'support.ended' "
                + "AND actor_user_id = ? AND target_id = ?", Integer.class, viewer.id(), target.id())).isEqualTo(1);

        // A view ends as soon as it no longer holds, and the next request is not carried out as the viewer.
        answer(204, post(viewer, path, why));
        jdbc.update("UPDATE user_roles SET role_id = ? WHERE user_id = ?", role("administrator"), viewer.id());
        refused(401, "support_ended", get(viewer, "/auth/me"));
        assertThat(ok(get(viewer, "/auth/me")).path("support").isNull()).isTrue();
        jdbc.update("UPDATE user_roles SET role_id = ? WHERE user_id = ?", role("super_admin"), viewer.id());
        answer(204, post(viewer, path, why));
        jdbc.update("UPDATE users SET status = 'suspended' WHERE id = ?", target.id());
        refused(401, "support_ended", get(viewer, "/profile"));
        // Signing out ends the view too.
        jdbc.update("UPDATE users SET status = 'active' WHERE id = ?", target.id());
        answer(204, post(viewer, path, why));
        answer(204, post(viewer, "/auth/logout", null));
        answer(401, get(viewer, "/auth/me"));
    }

    @Test
    void aDeletedAccountComesBackOrIsErased() {
        var admin = with("Restorer", "super_admin");
        var gone = Person.join(this, "Gone");
        var path = "/admin/deleted-users/" + gone.id();
        answer(404, post(admin, path + "/restore", null));
        answer(204, call(admin, "DELETE", "/admin/users/" + gone.id(), null));
        assertThat(ok(get(admin, "/admin/deleted-users?q=" + gone.email())).path("total").asInt()).isEqualTo(1);
        answer(204, post(admin, path + "/restore", null));
        var token = mailbox.find(dispatcher, gone.email(), LINK);
        var browser = new Browser(port, ORIGIN);
        ok(browser.post("/auth/invitations/accept",
                body("token", token, "name", "Back", "password", Person.PASSWORD, "acceptTerms", true)));
        assertThat(ok(browser.get("/auth/me")).path("teams").toString()).contains("Back");
        answer(204, call(admin, "DELETE", "/admin/users/" + gone.id(), null));
        answer(422, post(admin, path + "/erase", body("currentPassword", "not it at all")));
        answer(204, post(admin, path + "/erase", body("currentPassword", Person.PASSWORD)));
        answer(404, post(admin, path + "/restore", null));
        assertThat(ok(get(admin, "/admin/deleted-users?q=" + gone.email())).path("total").asInt()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE id = ? AND email IS NULL "
                + "AND erased_at IS NOT NULL", Integer.class, gone.id())).isEqualTo(1);
        // Someone who deletes their own account leaves nothing to bring back.
        var self = Person.join(this, "Leaver");
        answer(204, post(self, "/profile/delete", body("currentPassword", Person.PASSWORD)));
        answer(404, post(admin, "/admin/deleted-users/" + self.id() + "/restore", null));
    }

    @Test
    void aDeletedTeamComesBackWithItsPeople() {
        var admin = with("Undoer", "administrator");
        var owner = Person.join(this, "Founder");
        var name = "Lost " + owner.id();
        var team = answer(201, post(owner, "/teams", body("name", name))).path("id").asString();
        answer(204, call(owner, "DELETE", "/teams/" + team, body("currentPassword", Person.PASSWORD)));
        answer(404, get(owner, "/teams/" + team));
        assertThat(ok(get(admin, "/admin/deleted-teams?q=" + owner.id())).path("total").asInt()).isEqualTo(1);
        // Another team takes the address meanwhile, so the restored one gets a new one.
        answer(201, post(admin, "/teams", body("name", name)));
        answer(204, post(admin, "/admin/deleted-teams/" + team + "/restore", null));
        assertThat(ok(get(owner, "/teams/" + team)).path("name").asString()).isEqualTo(name);
        answer(404, post(admin, "/admin/deleted-teams/" + team + "/restore", null));
        // A team whose owner's account is deleted waits for the account.
        answer(204, call(owner, "DELETE", "/teams/" + team, body("currentPassword", Person.PASSWORD)));
        answer(204, call(admin, "DELETE", "/admin/users/" + owner.id(), null));
        answer(409, post(admin, "/admin/deleted-teams/" + team + "/restore", null));
    }
}
