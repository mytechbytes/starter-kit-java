package com.mytechbytes.starterkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.common.access.RequiresTeamPermission;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;

/** Teams, their members, invitations and roles, and the walls between them. */
class TeamTest extends IntegrationTest {

    private static final String MEMBER = "00000000-0000-7000-8000-000000000006";
    private static final String LINK = "team-invitation#token=([A-Za-z0-9_-]+)";

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping mapping;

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

    private static HttpResponse<String> patch(Person person, String path, String body) {
        return person.browser().send("PATCH", "/api/v1" + path, body);
    }

    private static HttpResponse<String> delete(Person person, String path, String body) {
        return person.browser().send("DELETE", "/api/v1" + path, body);
    }

    private String team(Person owner, String name) {
        return expect(201, owner.browser().post("/teams", body("name", name))).path("id").asString();
    }

    /** Puts someone into a team by inviting them and having them accept. */
    private String join(Person owner, String team, Person person, String roleId) {
        expect(201, owner.browser().post("/teams/" + team + "/invitations",
                body("email", person.email(), "roleId", roleId)));
        var token = mailbox.find(dispatcher, person.email(), LINK);
        ok(person.browser().post("/team-invitations/accept", body("token", token)));
        return jdbc.queryForObject("SELECT id FROM team_members WHERE team_id = ?::uuid AND user_id = ?",
                String.class, team, person.id());
    }

    @Test
    void makesListsChangesAndPutsAwayTeams() {
        var owner = Person.join(this, "Ola");
        var made = expect(201, owner.browser().post("/teams",
                body("name", " Design &\nBrand ", "description", "Pictures")));
        var id = made.path("id").asString();
        assertThat(made.path("name").asString()).isEqualTo("Design & Brand");
        assertThat(made.path("slug").asString()).startsWith("design-brand");
        assertThat(made.path("isOwner").asBoolean()).isTrue();
        assertThat(made.path("roleName").asString()).isEqualTo("Team Owner");
        assertThat(made.path("permissions").toString()).contains("team:teams.ownership.update");

        var listed = ok(owner.browser().get("/teams?sort=-name&q=brand"));
        assertThat(listed.path("total").asInt()).isEqualTo(1);
        expect(422, owner.browser().get("/teams?status=gone"));
        expect(422, owner.browser().post("/teams", body("name", "  ")));

        var changed = ok(patch(owner, "/teams/" + id,
                body("name", "Design", "description", "", "defaultRoleId", MEMBER, "invitationDays", 3)));
        assertThat(changed.path("description").isNull()).isTrue();
        assertThat(changed.path("invitationDays").asInt()).isEqualTo(3);
        expect(422, patch(owner, "/teams/" + id, body("name", "Design", "invitationDays", 31)));

        assertThat(ok(owner.browser().post("/teams/" + id + "/switch", null)).path("activeTeamId").asString())
                .isEqualTo(id);
        assertThat(ok(owner.browser().post("/teams/" + id + "/archive", null)).path("archivedAt").isNull())
                .isFalse();
        expect(409, owner.browser().post("/teams/" + id + "/switch", null));
        assertThat(ok(owner.browser().get("/auth/me")).path("teams").toString()).doesNotContain(id);
        ok(owner.browser().post("/teams/" + id + "/restore", null));

        var personal = ok(owner.browser().get("/teams?status=active")).path("items").toString();
        assertThat(personal).contains("\"isPersonal\":true");
        var own = jdbc.queryForObject("SELECT id FROM teams WHERE owner_user_id = ? AND is_personal", String.class,
                owner.id());
        expect(409, owner.browser().post("/teams/" + own + "/archive", null));
        expect(409, delete(owner, "/teams/" + own, body("currentPassword", Person.PASSWORD)));
        expect(409, owner.browser().post("/teams/" + own + "/invitations", body("email", "a@example.com")));

        expect(422, delete(owner, "/teams/" + id, body("currentPassword", "not it at all")));
        expect(204, delete(owner, "/teams/" + id, body("currentPassword", Person.PASSWORD)));
        expect(404, owner.browser().get("/teams/" + id));
    }

    @Test
    void letsNobodyReachAnotherTeam() {
        var owner = Person.join(this, "Una");
        var mine = team(owner, "Mine");
        var member = Person.join(this, "Mel");
        var memberId = join(owner, mine, member, MEMBER);
        var stranger = Person.join(this, "Str");
        var theirs = team(stranger, "Theirs");

        // Every address that names a team answers a stranger as though there were no such team.
        var asked = 0;
        for (var entry : mapping.getHandlerMethods().entrySet()) {
            if (entry.getValue().getMethodAnnotation(RequiresTeamPermission.class) == null) {
                continue;
            }
            var pattern = entry.getKey().getPatternValues().iterator().next();
            var path = pattern.replace("{teamId}", mine).replace("{memberId}", memberId)
                    .replaceAll("\\{[A-Za-z]+}", UUID.randomUUID().toString());
            var method = entry.getKey().getMethodsCondition().getMethods().iterator().next().name();
            var consumes = entry.getKey().getConsumesCondition().getConsumableMediaTypes().stream()
                    .map(Object::toString).findFirst().orElse("");
            HttpResponse<String> answer;
            if (consumes.startsWith("multipart/")) {
                answer = stranger.browser().send(method, path, "--x--", "Content-Type",
                        "multipart/form-data; boundary=x");
            } else {
                answer = stranger.browser().send(method, path, method.equals("GET") ? null : "{}");
            }
            assertThat(answer.statusCode()).as(method + " " + pattern + " " + answer.body()).isEqualTo(404);
            asked++;
        }
        assertThat(asked).isGreaterThan(20);

        // Nor can what belongs to one team be named through another.
        expect(404, stranger.browser().get("/teams/" + theirs + "/members/" + memberId));
        expect(404, delete(stranger, "/teams/" + theirs + "/members/" + memberId, null));
        var role = expect(201, owner.browser().post("/teams/" + mine + "/roles",
                body("name", "Hidden", "permissions", List.of()))).path("id").asString();
        expect(404, delete(stranger, "/teams/" + theirs + "/roles/" + role, null));
        expect(422, stranger.browser().post("/teams/" + theirs + "/invitations",
                body("email", "b@example.com", "roleId", role)));
        var invitation = expect(201, owner.browser().post("/teams/" + mine + "/invitations",
                body("email", "c-" + UUID.randomUUID() + "@example.com"))).path("id").asString();
        expect(404, delete(stranger, "/teams/" + theirs + "/invitations/" + invitation, null));
        assertThat(ok(stranger.browser().get("/teams")).path("items").toString()).doesNotContain(mine);
    }

    @Test
    void invitesByEmailAndJoinsWhoeverHoldsTheAddress() {
        var owner = Person.join(this, "Ivy");
        var team = team(owner, "Orbit");
        var address = "new-" + UUID.randomUUID() + "@example.com";
        var made = expect(201, owner.browser().post("/teams/" + team + "/invitations", body("email", address)));
        assertThat(made.path("status").asString()).isEqualTo("pending");
        assertThat(made.path("roleName").asString()).isEqualTo("Member");
        expect(409, owner.browser().post("/teams/" + team + "/invitations", body("email", address.toUpperCase())));
        var id = made.path("id").asString();
        expect(429, owner.browser().post("/teams/" + team + "/invitations/" + id + "/resend", null));
        jdbc.update("UPDATE team_invitations SET last_sent_at = now() - interval '2 minutes' WHERE id = ?::uuid", id);
        var first = mailbox.find(dispatcher, address, LINK);
        ok(owner.browser().post("/teams/" + team + "/invitations/" + id + "/resend", null));
        var token = mailbox.find(dispatcher, address, LINK);

        var visitor = new Browser(port, ORIGIN);
        // A new link replaces the old one.
        expect(410, visitor.post("/team-invitations/check", body("token", first)));
        var offer = ok(visitor.post("/team-invitations/check", body("token", token)));
        assertThat(offer.path("teamName").asString()).isEqualTo("Orbit");
        assertThat(offer.path("hasAccount").asBoolean()).isFalse();
        // Someone else's account cannot take it.
        var other = Person.join(this, "Oth");
        expect(403, other.browser().post("/team-invitations/accept", body("token", token)));

        var joined = ok(visitor.post("/team-invitations/register", body("token", token, "firstName", "Neo",
                "lastName", "Ng", "acceptTerms", true, "password", Person.PASSWORD)));
        assertThat(joined.path("status").asString()).isEqualTo("signed_in");
        assertThat(joined.path("session").path("user").path("emailVerified").asBoolean()).isTrue();
        assertThat(joined.path("session").path("teams").toString()).contains("Orbit");
        expect(410, new Browser(port, ORIGIN).post("/team-invitations/check", body("token", token)));
        var people = ok(owner.browser().get("/teams/" + team + "/members?sort=joinedAt"));
        assertThat(people.path("total").asInt()).isEqualTo(2);
        assertThat(ok(owner.browser().get("/teams/" + team + "/invitations?status=accepted")).path("total").asInt())
                .isEqualTo(1);
    }

    @Test
    void answersInvitationsFromWithinAndWithdrawsThem() {
        var owner = Person.join(this, "Wes");
        var team = team(owner, "Nest");
        var invited = Person.join(this, "Ana");
        mailbox.clear();
        var id = expect(201, owner.browser().post("/teams/" + team + "/invitations", body("email", invited.email())))
                .path("id").asString();
        var mine = ok(invited.browser().get("/team-invitations"));
        assertThat(mine.path("items").get(0).path("id").asString()).isEqualTo(id);
        var stranger = Person.join(this, "Sid");
        expect(404, stranger.browser().post("/team-invitations/" + id + "/accept", null));
        expect(204, invited.browser().post("/team-invitations/" + id + "/reject", null));
        assertThat(ok(invited.browser().get("/team-invitations")).path("items").size()).isZero();

        var again = expect(201, owner.browser().post("/teams/" + team + "/invitations",
                body("email", invited.email()))).path("id").asString();
        var token = mailbox.find(dispatcher, invited.email(), LINK);
        expect(204, delete(owner, "/teams/" + team + "/invitations/" + again, null));
        expect(410, invited.browser().post("/team-invitations/accept", body("token", token)));
        expect(409, delete(owner, "/teams/" + team + "/invitations/" + again, null));
        expect(201, owner.browser().post("/teams/" + team + "/invitations", body("email", invited.email())));
        var fresh = ok(invited.browser().get("/team-invitations")).path("items").get(0).path("id").asString();
        assertThat(ok(invited.browser().post("/team-invitations/" + fresh + "/accept", null)).path("teamId")
                .asString()).isEqualTo(team);
    }

    @Test
    void managesMembersWithinWhatOneMayDo() {
        var owner = Person.join(this, "Max");
        var team = team(owner, "Crew");
        var admin = Person.join(this, "Adm");
        var worker = Person.join(this, "Wor");
        var adminRole = "00000000-0000-7000-8000-000000000005";
        var adminId = join(owner, team, admin, adminRole);
        var workerId = join(owner, team, worker, MEMBER);

        // Only someone one already shares a team with can be added without being asked.
        var stranger = Person.join(this, "Far");
        expect(422, owner.browser().post("/teams/" + team + "/members",
                body("email", stranger.email(), "roleId", MEMBER)));
        expect(422, owner.browser().post("/teams/" + team + "/members",
                body("email", "nobody@nowhere.example", "roleId", MEMBER)));
        var second = team(owner, "Second");
        var added = expect(201, owner.browser().post("/teams/" + second + "/members",
                body("email", worker.email(), "roleId", MEMBER)));
        assertThat(added.path("status").asString()).isEqualTo("active");

        var owners = jdbc.queryForObject("SELECT id FROM team_members WHERE team_id = ?::uuid AND user_id = ?",
                String.class, team, owner.id());
        expect(403, delete(admin, "/teams/" + team + "/members/" + owners, null));
        expect(403, delete(admin, "/teams/" + team + "/members/" + adminId, null));
        expect(403, worker.browser().post("/teams/" + team + "/members/" + adminId + "/suspend", null));

        var seen = ok(admin.browser().get("/teams/" + team + "/members"));
        for (var person : seen.path("items")) {
            assertThat(person.path("manageable").asBoolean()).as(person.toString())
                    .isEqualTo(person.path("id").asString().equals(workerId));
        }

        ok(admin.browser().post("/teams/" + team + "/members/" + workerId + "/suspend", null));
        expect(404, worker.browser().get("/teams/" + team));
        ok(admin.browser().post("/teams/" + team + "/members/" + workerId + "/reactivate", null));
        ok(worker.browser().get("/teams/" + team));
        expect(204, delete(admin, "/teams/" + team + "/members/" + workerId, null));
        expect(409, delete(admin, "/teams/" + team + "/members/" + workerId, null));

        expect(409, owner.browser().post("/teams/" + team + "/leave", null));
        expect(403, admin.browser().post("/teams/" + team + "/ownership",
                body("memberId", adminId, "currentPassword", Person.PASSWORD)));
        var handed = ok(owner.browser().post("/teams/" + team + "/ownership",
                body("memberId", adminId, "currentPassword", Person.PASSWORD)));
        assertThat(handed.path("isOwner").asBoolean()).isFalse();
        assertThat(handed.path("roleName").asString()).isEqualTo("Team Admin");
        assertThat(ok(admin.browser().get("/teams/" + team)).path("roleName").asString()).isEqualTo("Team Owner");
        expect(204, owner.browser().post("/teams/" + team + "/leave", null));
        expect(404, owner.browser().get("/teams/" + team));
        assertThat(mailbox.to(dispatcher, worker.email())).isNotEmpty();
    }

    @Test
    void keepsTeamRolesWithinWhatTheirMakerHolds() {
        var owner = Person.join(this, "Rui");
        var team = team(owner, "Roles");
        var admin = Person.join(this, "Rae");
        join(owner, team, admin, "00000000-0000-7000-8000-000000000005");

        var listed = ok(owner.browser().get("/teams/" + team + "/roles"));
        assertThat(listed.path("permissions").toString()).contains("team:members.member.invite");
        expect(403, patch(owner, "/teams/" + team + "/roles/" + MEMBER, body("name", "X", "permissions", List.of())));
        expect(422, owner.browser().post("/teams/" + team + "/roles",
                body("name", "Heir", "permissions", List.of("team:teams.ownership.update"))));
        expect(422, owner.browser().post("/teams/" + team + "/roles",
                body("name", "Biller", "permissions", List.of("platform:users.user.read"))));
        // A team admin does not make roles.
        expect(403, admin.browser().post("/teams/" + team + "/roles",
                body("name", "Own", "permissions", List.of())));

        var made = expect(201, owner.browser().post("/teams/" + team + "/roles",
                body("name", "Greeter", "permissions", List.of("team:members.member.invite"))));
        assertThat(made.path("permissions").toString()).contains("team:teams.team.read", "team:members.member.read",
                "team:authorization.role.read");
        assertThat(made.path("editable").asBoolean()).isTrue();
        var role = made.path("id").asString();
        expect(422, owner.browser().post("/teams/" + team + "/roles",
                body("name", "greeter", "permissions", List.of())));

        var greeter = Person.join(this, "Gil");
        var greeterId = join(owner, team, greeter, role);
        // They may invite, and only to roles that do no more than theirs.
        expect(422, greeter.browser().post("/teams/" + team + "/invitations",
                body("email", "d@example.com", "roleId", "00000000-0000-7000-8000-000000000005")));
        expect(409, delete(owner, "/teams/" + team + "/roles/" + role, null));

        mailbox.clear();
        ok(patch(owner, "/teams/" + team + "/roles/" + role, body("name", "Greeter", "permissions", List.of())));
        expect(403, greeter.browser().post("/teams/" + team + "/invitations", body("email", "e@example.com")));
        assertThat(ok(greeter.browser().get("/notifications?category=team")).path("items").toString())
                .contains("Greeter");

        ok(patch(owner, "/teams/" + team + "/members/" + greeterId, body("roleId", MEMBER)));
        expect(204, delete(owner, "/teams/" + team + "/roles/" + role, null));
    }
}
