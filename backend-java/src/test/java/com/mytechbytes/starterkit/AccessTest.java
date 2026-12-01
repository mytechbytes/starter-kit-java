package com.mytechbytes.starterkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.common.access.OpenToAll;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.access.RequiresPermission;
import com.mytechbytes.starterkit.common.access.RequiresTeamPermission;
import com.mytechbytes.starterkit.common.access.SignedIn;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.filter.OncePerRequestFilter;

/** The rules of access, held on addresses made for the test, with real roles from the database. */
@Import({AccessTest.Addresses.class, AccessTest.SignedInBy.class})
class AccessTest extends IntegrationTest {

    private static final UUID ADMINISTRATOR = UUID.fromString("00000000-0000-7000-8000-000000000002");
    private static final UUID USER = UUID.fromString("00000000-0000-7000-8000-000000000003");
    private static final UUID TEAM_MEMBER = UUID.fromString("00000000-0000-7000-8000-000000000006");

    @RestController
    static class Addresses {
        @OpenToAll
        @GetMapping("/test/open")
        String open() {
            return "open";
        }

        @SignedIn
        @GetMapping("/test/signed-in")
        String signedIn() {
            return "in";
        }

        @RequiresPermission("platform:users.user.read")
        @GetMapping("/test/users")
        String users() {
            return "users";
        }

        @RequiresPermission("team:teams.team.read")
        @GetMapping("/test/team-permission-without-a-team")
        String misdeclared() {
            return "never";
        }

        @RequiresTeamPermission("team:teams.team.read")
        @GetMapping("/test/teams/{teamId}")
        String team(@PathVariable UUID teamId) {
            return "team";
        }

        @RequiresTeamPermission("team:teams.team.update")
        @GetMapping("/test/teams/{teamId}/settings")
        String settings(@PathVariable UUID teamId) {
            return "settings";
        }

        @GetMapping("/test/forgotten")
        String forgotten() {
            return "never";
        }

        @OpenToAll
        @GetMapping("/test/fault")
        String fault() {
            throw new IllegalStateException("the password is hunter2");
        }
    }

    /** Says who is calling without signing in, for these addresses alone. */
    @Component
    @Order
    static class SignedInBy extends OncePerRequestFilter {
        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            var user = request.getHeader("X-Test-User");
            if (user != null) {
                var principal = new Principal(UUID.fromString(user), UUID.randomUUID());
                var context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(new UsernamePasswordAuthenticationToken(principal, null, List.of()));
                SecurityContextHolder.setContext(context);
            }
            chain.doFilter(request, response);
        }
    }

    private UUID withRole(UUID role) {
        var user = activeUser();
        jdbc.update("INSERT INTO user_roles (user_id, role_id) VALUES (?, ?)", user, role);
        return user;
    }

    private int status(String path, UUID user) throws Exception {
        return user == null ? get(path).statusCode() : get(path, "X-Test-User", user.toString()).statusCode();
    }

    @Test
    void holdsEachAddressToItsRule() throws Exception {
        var administrator = withRole(ADMINISTRATOR);
        var ordinary = withRole(USER);

        assertThat(status("/test/open", null)).isEqualTo(200);
        assertThat(status("/test/signed-in", null)).isEqualTo(401);
        assertThat(status("/test/signed-in", ordinary)).isEqualTo(200);
        assertThat(status("/test/users", null)).isEqualTo(401);
        assertThat(status("/test/users", ordinary)).isEqualTo(403);
        assertThat(status("/test/users", administrator)).isEqualTo(200);
        assertThat(status("/test/team-permission-without-a-team", administrator)).isEqualTo(403);
    }

    @Test
    void anAddressWithoutARuleAnswersNobody() throws Exception {
        assertThat(status("/test/forgotten", null)).isEqualTo(403);
        assertThat(status("/test/forgotten", withRole(ADMINISTRATOR))).isEqualTo(403);
    }

    @Test
    void aChangeOfStandingCountsAtOnce() throws Exception {
        var administrator = withRole(ADMINISTRATOR);
        assertThat(status("/test/users", administrator)).isEqualTo(200);
        jdbc.update("UPDATE users SET status = 'suspended' WHERE id = ?", administrator);
        assertThat(status("/test/users", administrator)).isEqualTo(403);
    }

    @Test
    void keepsTeamsApart() throws Exception {
        var owner = activeUser();
        var member = activeUser();
        var outsider = withRole(ADMINISTRATOR);
        var team = UUID.randomUUID();
        var membership = UUID.randomUUID();
        jdbc.update("INSERT INTO teams (id, name, slug, owner_user_id) VALUES (?, 'Acme', ?, ?)", team, "t-" + team, owner);
        jdbc.update("INSERT INTO team_members (id, team_id, user_id, status) VALUES (?, ?, ?, 'active')",
                membership, team, member);
        jdbc.update("INSERT INTO team_member_roles (member_id, team_id, role_id) VALUES (?, ?, ?)",
                membership, team, TEAM_MEMBER);

        var path = "/test/teams/" + team;
        assertThat(status(path, null)).isEqualTo(401);
        assertThat(status(path, member)).isEqualTo(200);
        assertThat(status(path + "/settings", member)).isEqualTo(403);
        // Someone outside is told there is nothing there, whatever the platform lets them do.
        assertThat(status(path, outsider)).isEqualTo(404);
        assertThat(status("/test/teams/" + UUID.randomUUID(), member)).isEqualTo(404);
        assertThat(status("/test/teams/not-a-team", member)).isEqualTo(404);

        jdbc.update("UPDATE team_members SET status = 'suspended' WHERE id = ?", membership);
        assertThat(status(path, member)).isEqualTo(404);
    }

    @Test
    void aFaultTellsNothingOfItself() throws Exception {
        var answer = get("/test/fault");
        assertThat(answer.statusCode()).isEqualTo(500);
        assertThat(answer.body()).isEqualTo(
                "{\"error\":{\"code\":\"internal_error\",\"message\":\"Something went wrong. Please try again.\"}}");
    }
}
