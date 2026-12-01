package com.mytechbytes.starterkit.search.service;

import com.mytechbytes.starterkit.common.modules.Searchable;
import java.util.LinkedHashMap;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.common.ratelimit.RateLimit;
import com.mytechbytes.starterkit.common.ratelimit.RateLimiter;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import com.mytechbytes.starterkit.search.dto.Found;
import com.mytechbytes.starterkit.search.repository.Lookups;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Finds people and teams by what they are called, and shows each caller only what they could open anyway. It keeps no
 * index of its own and decides access by the same permissions as the lists it searches.
 */
@Service
public class SearchService {

    /** The fewest characters searched for, one would match nearly everything, and the most. */
    private static final int MIN_LENGTH = 2;
    private static final int MAX_LENGTH = 100;
    /** How many of each kind are answered. */
    private static final int MOST = 5;
    private static final RateLimit LIMIT = new RateLimit("search", 120, Duration.ofMinutes(1));

    private final Lookups lookups;
    private final RoleService roles;
    private final RateLimiter limiter;

    private final List<Searchable> kinds;

    SearchService(Lookups lookups, RoleService roles, RateLimiter limiter, List<Searchable> kinds) {
        this.kinds = kinds;
        this.lookups = lookups;
        this.roles = roles;
        this.limiter = limiter;
    }

    /** Searches everything the user may see for the words. */
    @Transactional(readOnly = true)
    public Found find(UUID userId, String query) {
        var words = query == null ? "" : query.strip();
        var length = words.codePointCount(0, words.length());
        if (length < MIN_LENGTH || length > MAX_LENGTH || words.indexOf('\0') >= 0) {
            return Found.nothing();
        }
        limiter.hit(LIMIT, userId.toString());
        var may = roles.platformPermissions(userId);
        // Everything of a kind for someone who may see all of it, otherwise only the teams in which they may.
        var people = may.contains("platform:users.user.read")
                ? lookups.people(words, MOST).stream().map(row -> new Found.Person((UUID) row[0], (String) row[1],
                        (String) row[2], (String) row[3], null, null, "")).toList()
                : among(userId, "team:members.member.read", teams -> lookups.members(words, teams, MOST)).stream()
                        .map(row -> new Found.Person((UUID) row[0], (String) row[1], (String) row[2], "",
                                (UUID) row[3], (UUID) row[4], (String) row[5]))
                        .toList();
        var allTeams = may.contains("platform:teams.team.read");
        var teams = (allTeams ? lookups.teams(words, MOST)
                : among(userId, "team:teams.team.read", held -> lookups.teamsAmong(words, held, MOST))).stream()
                .map(row -> new Found.Team((UUID) row[0], (String) row[1], (String) row[2], (Boolean) row[4],
                        (Boolean) row[5], allTeams))
                .toList();
        var more = new LinkedHashMap<String, List<?>>();
        for (var kind : kinds) {
            // Listed even while there is nothing to find, as the description promises.
            more.put(kind.key(), !kind.on() ? List.of()
                    : may.contains(kind.all()) ? kind.everywhere(words, MOST)
                    : among(userId, kind.inTeam(), held -> kind.among(words, held, MOST)));
        }
        return new Found(people, teams, more);
    }

    private <T> List<T> among(UUID userId, String permission,
            java.util.function.Function<List<UUID>, List<T>> search) {
        var teams = roles.teamsHolding(userId, permission);
        return teams.isEmpty() ? List.of() : search.apply(teams);
    }
}
