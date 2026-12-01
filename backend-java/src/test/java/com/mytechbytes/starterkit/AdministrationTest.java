package com.mytechbytes.starterkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import com.mytechbytes.starterkit.admin.service.Appoint;
import com.mytechbytes.starterkit.common.access.RequiresPermission;
import com.mytechbytes.starterkit.rbac.service.RoleNews;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;

/** What the installation's administrators do: people, roles, teams, settings, the record, flags and wording. */
class AdministrationTest extends IntegrationTest {

    private static final String LINK = "#token=([A-Za-z0-9_-]+)";

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    @Autowired
    private RoleNews news;

    @Autowired
    private Appoint appoint;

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

    @Test
    void everyAdministrationAddressRefusesThoseWithoutItsPermission() {
        var plain = Person.join(this, "Plain");
        var nobody = new Browser(port, ORIGIN);
        var asked = new TreeMap<String, String>();
        mappings.getHandlerMethods().forEach((mapping, handler) -> {
            var rule = handler.getMethodAnnotation(RequiresPermission.class);
            if (rule == null || !rule.value().startsWith("platform:")) {
                return;
            }
            for (var method : mapping.getMethodsCondition().getMethods()) {
                for (var path : mapping.getPathPatternsCondition().getPatternValues()) {
                    asked.put(method + " " + path, rule.value());
                }
            }
        });
        assertThat(asked.size()).isGreaterThan(40);
        asked.keySet().forEach(address -> {
            var method = address.split(" ")[0];
            var path = address.split(" ")[1].replaceAll("\\{[^}]+}", UUID.randomUUID().toString());
            var sent = method.equals("GET") || method.equals("DELETE") ? null : "{}";
            assertThat(nobody.send(method, path, sent).statusCode()).as("signed out: " + address).isEqualTo(401);
            var refused = plain.browser().send(method, path, sent);
            assertThat(refused.statusCode()).as("without permission: " + address + " " + refused.body())
                    .isEqualTo(403);
        });
        // Every address under /admin asks for a platform permission.
        mappings.getHandlerMethods().forEach((mapping, handler) -> {
            if (mapping.getPathPatternsCondition().getPatternValues().stream()
                    .anyMatch(path -> path.startsWith("/api/v1/admin/"))) {
                var rule = handler.getMethodAnnotation(RequiresPermission.class);
                assertThat(rule).as(handler.toString()).isNotNull();
                assertThat(rule.value()).startsWith("platform:");
            }
        });
    }

    @Test
    void theServerCommandMakesAnAdministrator() {
        var email = "first-" + UUID.randomUUID() + "@example.com";
        assertThatThrownBy(() -> appoint.administrator(email, "")).isInstanceOf(Appoint.Refused.class);
        assertThat(appoint.administrator(email, "First Admin")).isEqualTo(Appoint.Done.INVITED);
        var token = mailbox.find(dispatcher, email, LINK);
        var browser = new Browser(port, ORIGIN);
        ok(browser.post("/auth/invitations/accept",
                body("token", token, "name", "First", "password", Person.PASSWORD, "acceptTerms", true)));
        ok(browser.get("/admin/settings"));
        var person = Person.join(this, "Promoted");
        assertThat(appoint.administrator(person.email(), "")).isEqualTo(Appoint.Done.PROMOTED);
        ok(get(person, "/admin/settings"));
    }

    @Test
    void anAddedPersonTakesUpTheirInvitationOnce() {
        var admin = administrator("Ada");
        var email = "invited-" + UUID.randomUUID() + "@example.com";
        var made = answer(201, post(admin, "/admin/users", body("name", "Nina Rao", "email", email)));
        assertThat(made.path("user").path("status").asString()).isEqualTo("invited");
        assertThat(made.path("registration").path("addedBy").asString()).isEqualTo("Ada Park");
        answer(422, post(admin, "/admin/users", body("name", "Again", "email", email)));
        var first = mailbox.find(dispatcher, email, LINK);
        var id = made.path("user").path("id").asString();
        answer(204, post(admin, "/admin/users/" + id + "/invite", null));
        var token = mailbox.find(dispatcher, email, LINK);
        var visitor = new Browser(port, ORIGIN);
        answer(410, visitor.post("/auth/invitations/check", body("token", first)));
        var offer = ok(visitor.post("/auth/invitations/check", body("token", token)));
        assertThat(offer.path("email").asString()).isEqualTo(email);
        answer(422, visitor.post("/auth/invitations/accept",
                body("token", token, "name", "Nina", "password", Person.PASSWORD, "acceptTerms", false)));
        var joined = ok(visitor.post("/auth/invitations/accept",
                body("token", token, "name", "Nina", "password", Person.PASSWORD, "acceptTerms", true)));
        assertThat(joined.path("status").asString()).isEqualTo("signed_in");
        assertThat(ok(visitor.get("/auth/me")).path("user").path("name").asString()).isEqualTo("Nina");
        answer(410, visitor.post("/auth/invitations/check", body("token", token)));
    }

    @Test
    void nobodyChangesSomeoneWhoCanDoMoreThanTheyCan() {
        var boss = administrator("Boss");
        var helper = Person.join(this, "Helper");
        give(helper.id(), "administrator");
        var worker = Person.join(this, "Worker");
        // Feature flags are the Super Administrator's to switch, so an Administrator can do less.
        answer(403, post(helper, "/admin/users/" + boss.id() + "/suspend", null));
        answer(422, call(helper, "PATCH", "/admin/users/" + worker.id(),
                body("name", "Worker", "email", worker.email(), "roleId", role("super_admin"))));
        answer(403, post(helper, "/admin/users/" + helper.id() + "/suspend", null));
        answer(204, post(helper, "/admin/users/" + worker.id() + "/suspend", null));
        answer(401, get(worker, "/auth/me"));
        answer(403, new Browser(port, ORIGIN).post("/auth/login",
                body("email", worker.email(), "password", Person.PASSWORD)));
        answer(409, post(helper, "/admin/users/" + worker.id() + "/suspend", null));
        answer(204, post(helper, "/admin/users/" + worker.id() + "/activate", null));
        ok(new Browser(port, ORIGIN).post("/auth/login",
                body("email", worker.email(), "password", Person.PASSWORD)));
    }

    @Test
    void severalAccountsAreChangedTogetherOrNotAtAll() {
        var admin = administrator("Bulk");
        var one = Person.join(this, "One");
        var two = Person.join(this, "Two");
        var refused = post(admin, "/admin/users/bulk",
                body("action", "suspend", "ids", List.of(one.id(), admin.id(), two.id())));
        assertThat(answer(403, refused).path("error").path("message").asString()).startsWith("Bulk Park: ");
        ok(get(one, "/auth/me"));
        assertThat(ok(post(admin, "/admin/users/bulk",
                body("action", "suspend", "ids", List.of(one.id(), two.id())))).path("changed").asInt()).isEqualTo(2);
        answer(401, get(one, "/auth/me"));
        answer(204, call(admin, "DELETE", "/admin/users/" + two.id(), null));
        answer(404, get(admin, "/admin/users/" + two.id()));
        // The address is free again.
        answer(201, post(admin, "/admin/users", body("name", "Two Again", "email", two.email())));
    }

    @Test
    void theOnlyAdministratorStays() {
        var admin = administrator("Only");
        var other = administrator("Other");
        jdbc.update("UPDATE user_roles SET role_id = ? WHERE role_id = ? AND user_id NOT IN (?, ?)", role("user"),
                role("super_admin"), admin.id(), other.id());
        answer(204, post(admin, "/admin/users/" + other.id() + "/suspend", null));
        // Another administrator in a lesser role cannot take the last one away.
        var helper = Person.join(this, "Second");
        give(helper.id(), "administrator");
        answer(403, post(helper, "/admin/users/" + admin.id() + "/deactivate", null));
        answer(409, post(admin, "/profile/delete", body("currentPassword", Person.PASSWORD)));
    }

    @Test
    void helpingTheLockedOut() {
        var admin = administrator("Helpful");
        var locked = Person.join(this, "Locked");
        var path = "/admin/users/" + locked.id();
        answer(409, post(admin, path + "/two-step-off", body("currentPassword", Person.PASSWORD)));
        var secret = ok(post(locked, "/security/mfa/setup", body("currentPassword", Person.PASSWORD)))
                .path("secret").asString();
        ok(post(locked, "/security/mfa/enable", body("code", Person.code(secret, 0))));
        answer(422, post(admin, path + "/two-step-off", body("currentPassword", "not it at all")));
        answer(204, post(admin, path + "/two-step-off", body("currentPassword", Person.PASSWORD)));
        answer(401, get(locked, "/auth/me"));

        var next = "moved-" + UUID.randomUUID() + "@example.com";
        answer(422, post(admin, path + "/recovery",
                body("email", locked.email(), "currentPassword", Person.PASSWORD)));
        answer(204, post(admin, path + "/recovery", body("email", next, "currentPassword", Person.PASSWORD)));
        assertThat(mailbox.to(dispatcher, locked.email())).anyMatch(m -> m.text().contains(next));
        var token = mailbox.find(dispatcher, next, LINK);
        var browser = new Browser(port, ORIGIN);
        assertThat(ok(browser.post("/auth/email/check", body("token", token))).path("purpose").asString())
                .isEqualTo("recover");
        answer(422, browser.post("/auth/email/verify", body("token", token, "password", "short")));
        var in = ok(browser.post("/auth/email/verify",
                body("token", token, "password", "a second long password")));
        assertThat(in.path("status").asString()).isEqualTo("signed_in");
        assertThat(ok(browser.get("/auth/me")).path("user").path("email").asString()).isEqualTo(next);
        answer(401, new Browser(port, ORIGIN).post("/auth/login",
                body("email", next, "password", Person.PASSWORD)));
    }

    @Test
    void rolesAreMadeGivenAndTakenAway() {
        var admin = administrator("Rolly");
        var name = "Auditors " + UUID.randomUUID().toString().substring(0, 8);
        var made = answer(201, post(admin, "/admin/roles", body("scope", "platform", "name", name, "permissions",
                List.of("platform:audit.log.read"))));
        var id = made.path("id").asString();
        answer(422, post(admin, "/admin/roles", body("scope", "platform", "name", name)));
        answer(422, post(admin, "/admin/roles", body("scope", "team", "name", name + " t", "permissions",
                List.of("platform:audit.log.read"))));
        var worker = Person.join(this, "Reader");
        answer(403, get(worker, "/admin/audit"));
        ok(call(admin, "PATCH", "/admin/users/" + worker.id(),
                body("name", "Reader", "email", worker.email(), "roleId", id)));
        ok(get(worker, "/admin/audit"));
        answer(409, call(admin, "DELETE", "/admin/roles/" + id, null));
        ok(call(admin, "PUT", "/admin/roles/" + id + "/permissions", body("permissions", List.of())));
        answer(403, get(worker, "/admin/audit"));
        news.send();
        assertThat(ok(get(admin, "/admin/roles/" + id + "/members")).path("total").asInt()).isEqualTo(1);
        answer(403, call(admin, "DELETE", "/admin/roles/" + role("super_admin"), null));
        answer(403, call(admin, "PUT", "/admin/roles/" + role("super_admin") + "/permissions",
                body("permissions", List.of())));
        ok(call(admin, "PATCH", "/admin/users/" + worker.id(),
                body("name", "Reader", "email", worker.email(), "roleId", role("user"))));
        // The role held no permission over one's own things, so the news of it is read now.
        assertThat(ok(get(worker, "/notifications?pageSize=50")).path("items").toString()).contains(name);
        answer(204, call(admin, "DELETE", "/admin/roles/" + id, null));
        assertThat(ok(get(admin, "/admin/permissions")).path("items").size()).isGreaterThan(40);
        assertThat(ok(get(admin, "/admin/roles?sort=-userCount&pageSize=100")).path("total").asInt())
                .isGreaterThan(3);
    }

    @Test
    void administratorsRunAnyTeam() {
        var admin = administrator("Teamster");
        var owner = Person.join(this, "Owner");
        var other = Person.join(this, "Member");
        var team = answer(201, post(owner, "/teams", body("name", "Foundry " + owner.id()))).path("id").asString();
        var path = "/admin/teams/" + team;
        var roles = ok(get(admin, path + "/roles")).path("items");
        var memberRole = roles.get(roles.size() - 1).path("id").asString();
        answer(422, post(admin, path + "/members", body("email", admin.email(), "roleId", memberRole)));
        assertThat(ok(post(admin, path + "/members", body("email", other.email(), "roleId", memberRole)))
                .path("memberCount").asInt()).isEqualTo(2);
        var members = ok(get(admin, path + "/members")).path("items");
        var joined = "";
        var owning = "";
        for (var member : members) {
            if (member.path("userId").asString().equals(other.id().toString())) {
                joined = member.path("memberId").asString();
            } else {
                owning = member.path("memberId").asString();
            }
        }
        answer(409, call(admin, "DELETE", path + "/members/" + owning, null));
        assertThat(ok(post(admin, path + "/owner", body("memberId", joined))).path("ownerId").asString())
                .isEqualTo(other.id().toString());
        ok(call(admin, "DELETE", path + "/members/" + owning, null));
        assertThat(ok(post(admin, path + "/archive", null)).path("archivedAt").isNull()).isFalse();
        assertThat(ok(post(admin, path + "/restore", null)).path("archivedAt").isNull()).isTrue();
        assertThat(ok(get(admin, "/admin/teams?q=Foundry&sort=-members")).path("total").asInt()).isPositive();
        assertThat(ok(get(admin, "/admin/users/" + other.id() + "/teams")).path("items").toString()).contains(team);
        assertThat(mailbox.to(dispatcher, other.email())).anyMatch(m -> m.text().contains("was archived"));
        answer(204, call(admin, "DELETE", path, null));
        answer(404, get(admin, path));
    }

    @Test
    void settingsAreCheckedSavedAndRecorded() {
        var admin = administrator("Setter");
        var before = ok(get(admin, "/admin/settings"));
        var changed = (tools.jackson.databind.node.ObjectNode) before.deepCopy();
        changed.put("sessionTimeoutMinutes", 1);
        changed.put("timezone", "Nowhere/Here");
        changed.put("defaultPlatformRoleId", role("administrator").toString());
        var fields = answer(422, call(admin, "PUT", "/admin/settings", json.writeValueAsString(changed)))
                .path("error").path("fields");
        assertThat(fields.propertyNames()).contains("sessionTimeoutMinutes", "timezone", "defaultPlatformRoleId");
        var closed = (tools.jackson.databind.node.ObjectNode) before.deepCopy();
        closed.put("allowRegistration", false);
        try {
            ok(call(admin, "PUT", "/admin/settings", json.writeValueAsString(closed)));
            answer(403, new Browser(port, ORIGIN).post("/auth/register", body("firstName", "Late", "lastName", "Comer",
                    "email", UUID.randomUUID() + "@example.com", "password", Person.PASSWORD, "acceptTerms", true)));
            var entries = ok(get(admin, "/admin/audit?q=settings.changed&actorId=" + admin.id())).path("items");
            assertThat(entries.get(0).path("metadata").path("changed").toString()).contains("allow_registration");
        } finally {
            ok(call(admin, "PUT", "/admin/settings", json.writeValueAsString(before)));
        }
    }

    @Test
    void theRecordIsReadAndCopied() {
        var admin = administrator("Auditor");
        jdbc.update("UPDATE user_profiles SET display_name = ? WHERE user_id = ?", "=SUM(A1), \"x\"", admin.id());
        ok(get(admin, "/admin/audit?userId=" + admin.id() + "&category=security"));
        answer(422, get(admin, "/admin/audit?from=yesterday"));
        var file = get(admin, "/admin/audit/export?userId=" + admin.id());
        assertThat(file.statusCode()).isEqualTo(200);
        assertThat(file.headers().firstValue("Content-Disposition").orElse("")).contains("audit-log-");
        assertThat(file.body()).startsWith("When (UTC),Who,Who (id),Action")
                .contains("\"'=SUM(A1), \"\"x\"\"\"");
        assertThat(ok(get(admin, "/admin/audit?q=audit.exported&actorId=" + admin.id())).path("total").asInt())
                .isEqualTo(1);
        assertThat(ok(get(admin, "/admin/users/" + admin.id() + "/activity")).path("total").asInt()).isPositive();
        assertThat(ok(get(admin, "/admin/users/" + admin.id() + "/sessions")).path("items").size()).isEqualTo(1);
        assertThat(ok(get(admin, "/admin/deliveries?channel=email")).path("total").asInt()).isPositive();
        var dashboard = ok(get(admin, "/admin/dashboard?range=7d"));
        assertThat(dashboard.path("registrations").size()).isEqualTo(7);
        assertThat(dashboard.path("totals").path("users").asInt()).isPositive();
        assertThat(dashboard.path("payments").isArray()).isEqualTo(builtWith("billing"));
        assertThat(dashboard.path("health").toString()).contains("worker");
        assertThat(ok(get(admin, "/admin/users?q=" + admin.email())).path("total").asInt()).isEqualTo(1);
    }

    @Test
    void featuresAreSwitchedForEveryoneOrSomeTeams() {
        var admin = administrator("Flagger");
        var owner = Person.join(this, "Flagged");
        var team = answer(201, post(owner, "/teams", body("name", "Flags " + owner.id()))).path("id").asString();
        try {
            ok(call(admin, "PATCH", "/admin/features/team_creation", body("enabled", false)));
            answer(403, post(owner, "/teams", body("name", "Another")));
            assertThat(ok(new Browser(port, ORIGIN).get("/features")).path("features").path("team_creation")
                    .asBoolean()).isFalse();
        } finally {
            ok(call(admin, "PATCH", "/admin/features/team_creation", body("enabled", true)));
        }
        answer(409, call(admin, "DELETE", "/admin/features/team_creation", null));
        var key = "beta." + UUID.randomUUID().toString().substring(0, 8);
        answer(201, post(admin, "/admin/features", body("key", key, "name", "Beta")));
        answer(422, post(admin, "/admin/features", body("key", key, "name", "Beta")));
        ok(call(admin, "PATCH", "/admin/features/" + key, body("enabled", true, "audience",
                Map.of("targeted", true, "teamIds", List.of(team), "planIds", List.of(), "percent", 0))));
        assertThat(ok(get(owner, "/teams/" + team + "/features")).path("features").path(key).asBoolean()).isTrue();
        assertThat(ok(get(owner, "/features")).path("features").path(key).asBoolean()).isFalse();
        assertThat(ok(get(admin, "/admin/feature-targets?q=Flags")).path("teams").toString()).contains(team);
        var left = ok(call(admin, "DELETE", "/admin/features/" + key, null)).path("items").toString();
        assertThat(left).doesNotContain(key);
    }

    @Test
    void wordingIsChangedAndLanguagesOffered() {
        var admin = administrator("Worder");
        var visitor = new Browser(port, ORIGIN);
        var shipped = visitor.get("/i18n/web/hi");
        assertThat(shipped.statusCode()).isEqualTo(200);
        var tag = shipped.headers().firstValue("ETag").orElseThrow();
        assertThat(visitor.send("GET", "/api/v1/i18n/web/hi", null, "If-None-Match", tag).statusCode())
                .isEqualTo(304);
        var sentence = "Please sign in.";
        var change = body("platform", "server", "language", "en", "key", sentence, "value", "Sign in first.");
        try {
            answer(204, call(admin, "PUT", "/admin/i18n/translations", change));
            assertThat(body(visitor.get("/auth/me")).path("error").path("message").asString())
                    .isEqualTo("Sign in first.");
            var rows = ok(get(admin, "/admin/i18n/translations?platform=server&language=en&state=changed"));
            assertThat(rows.path("items").toString()).contains("Sign in first.");
        } finally {
            answer(204, post(admin, "/admin/i18n/translations/reset",
                    body("platform", "server", "language", "en", "key", sentence)));
        }
        assertThat(body(visitor.get("/auth/me")).path("error").path("message").asString()).isEqualTo(sentence);
        // What is filled in must stay.
        var wrong = body("platform", "server", "language", "hi", "messages", Map.of(sentence, "{name}"));
        answer(422, post(admin, "/admin/i18n/translations/import", wrong));
        var code = "ta";
        if (jdbc.queryForObject("SELECT count(*) FROM languages WHERE code = ?", Integer.class, code) == 0) {
            answer(204, post(admin, "/admin/i18n/languages",
                    body("code", code, "name", "Tamil", "nativeName", "Tamil")));
        }
        answer(404, visitor.get("/i18n/web/" + code));
        try {
            answer(204, call(admin, "PATCH", "/admin/i18n/languages/" + code,
                    body("name", "Tamil", "nativeName", "Tamil", "enabled", true)));
            ok(visitor.get("/i18n/web/" + code));
            assertThat(ok(visitor.get("/i18n/languages")).path("languages").toString()).contains("Tamil");
        } finally {
            answer(204, call(admin, "PATCH", "/admin/i18n/languages/" + code,
                    body("name", "Tamil", "nativeName", "Tamil", "enabled", false)));
        }
        answer(409, call(admin, "PATCH", "/admin/i18n/languages/en",
                body("name", "English", "nativeName", "English", "enabled", false)));
        assertThat(ok(get(admin, "/admin/i18n/languages")).path("items").get(0).path("progress").size())
                .isEqualTo(3);
        ok(get(admin, "/admin/i18n/translations/export?platform=web&language=hi"));
    }
}
