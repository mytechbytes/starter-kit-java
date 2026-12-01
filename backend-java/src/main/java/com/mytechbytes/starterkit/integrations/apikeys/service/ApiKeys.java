package com.mytechbytes.starterkit.integrations.apikeys.service;

import java.util.stream.Stream;
import com.mytechbytes.starterkit.teams.service.TeamPrograms;
import com.mytechbytes.starterkit.integrations.IntegrationsModule;
import java.time.Clock;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;

import com.mytechbytes.starterkit.integrations.apikeys.dto.ApiKeyViews;
import com.mytechbytes.starterkit.integrations.apikeys.entity.ApiKey;
import com.mytechbytes.starterkit.integrations.apikeys.repository.ApiKeyRepository;
import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.crypto.Tokens;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.common.list.NativePage;
import com.mytechbytes.starterkit.common.ratelimit.RateLimit;
import com.mytechbytes.starterkit.common.ratelimit.RateLimiter;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.common.text.Text;
import com.mytechbytes.starterkit.common.web.KeyHeader;
import com.mytechbytes.starterkit.common.web.RequestInfo;
import com.mytechbytes.starterkit.features.service.FeatureFlags;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import com.mytechbytes.starterkit.rbac.service.TeamHolder;
import com.mytechbytes.starterkit.teams.service.PlanLimits;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Keys with which programs call the API. A key belongs to one team and carries the permissions chosen for it. It acts
 * in the name of whoever made it, and may never do more than that person still can in that team: when they leave it, or
 * lose a permission, so does the key.
 */
@Service
public class ApiKeys {

    private static final String UPDATE = "team:integrations.key.update";
    /** In every key: without it a key cannot so much as see which team it is for. */
    private static final String SEE_TEAM = "team:teams.team.read";
    /**
     * The permissions of a team itself that a key may be given. Deleting or archiving a team, handing it on, changing
     * its roles and managing keys and webhooks stay with people.
     */
    private static final List<String> TEAM_PERMISSIONS = List.of(SEE_TEAM, "team:teams.team.update",
            "team:members.member.read", "team:members.member.create", "team:members.member.invite",
            "team:members.member.update", "team:members.member.remove", "team:authorization.role.read");
    private static final int MOST_LIVE = 20;
    private static final int MOST_DAYS = 365;
    private static final int MOST_RATE = 1000;
    private static final int USUAL_RATE = 120;
    /** How much of a key is kept to tell keys apart. */
    private static final int SHOWN = KeyHeader.PREFIX.length() + 6;
    /** Keys that are not recognised, by caller. */
    private static final RateLimit FAILURES = new RateLimit("api_key_failures", 30, Duration.ofMinutes(1));

    private final ApiKeyRepository keys;
    private final RoleService roles;
    private final TeamHolder teams;
    private final PlanLimits plans;
    private final FeatureFlags features;
    private final RateLimiter limiter;
    private final AuditRecorder audit;
    private final TransactionTemplate transaction;
    private final Clock clock;
    /** What a key may be given: a team's own permissions, and those modules open to programs. */
    private final List<String> grantable;

    ApiKeys(ApiKeyRepository keys, RoleService roles, TeamHolder teams, PlanLimits plans, FeatureFlags features,
            RateLimiter limiter, AuditRecorder audit, TransactionTemplate transaction, Clock clock,
            List<TeamPrograms> modules) {
        this.grantable = Stream.concat(TEAM_PERMISSIONS.stream(),
                modules.stream().flatMap(m -> m.keyPermissions().stream())).toList();
        this.keys = keys;
        this.roles = roles;
        this.teams = teams;
        this.plans = plans;
        this.features = features;
        this.limiter = limiter;
        this.audit = audit;
        this.transaction = transaction;
        this.clock = clock;
    }

    /** The person signed in: a program cannot manage keys. */
    private static UUID person() {
        return Principal.current().filter(who -> who.key() == null).orElseThrow(ApiException::forbidden).userId();
    }

    private void record(String action, UUID teamId, UUID keyId, Map<String, Object> metadata) {
        audit.record(new AuditEntry(AuditEntry.Category.TEAM, action, "api_key", keyId, teamId, metadata));
    }

    /** Makes a key and returns it, the only time it can be seen. */
    public String create(UUID teamId, ApiKeyViews.New input) {
        var by = person();
        var problems = new LinkedHashMap<String, Text>();
        var name = input.name() == null ? "" : String.join(" ", input.name().strip().split("\\s+"));
        var length = name.codePointCount(0, name.length());
        if (length == 0 || length > 80) {
            problems.put("name", Text.of(Message.MAX_80_NAME));
        }
        if (input.expiresInDays() < 1 || input.expiresInDays() > MOST_DAYS) {
            problems.put("expiresInDays", Text.of(Message.KEY_DAYS));
        }
        var rate = input.ratePerMinute() == 0 ? USUAL_RATE : input.ratePerMinute();
        if (rate < 1 || rate > MOST_RATE) {
            problems.put("ratePerMinute", Text.of(Message.KEY_RATE));
        }
        var secret = KeyHeader.PREFIX + Tokens.next();
        transaction.executeWithoutResult(status -> {
            teams.hold(teamId);
            var held = roles.heldInTeam(by, teamId);
            if (held.isEmpty()) {
                throw ApiException.notFound();
            }
            if (!held.contains(UPDATE)) {
                throw ApiException.forbidden();
            }
            var wanted = new TreeSet<String>();
            wanted.add(SEE_TEAM);
            for (var permission : input.permissions() == null ? List.<String>of() : input.permissions()) {
                if (permission == null || !grantable.contains(permission)) {
                    problems.put("permissions", Text.of(Message.NOT_FOR_A_KEY));
                } else if (!held.contains(permission)) {
                    problems.put("permissions", Text.of(Message.KEY_ONLY_YOURS));
                } else {
                    wanted.add(permission);
                }
            }
            if (!problems.isEmpty()) {
                throw ApiException.invalidInputs(problems);
            }
            var now = clock.instant();
            var live = keys.live(teamId, now);
            if (live >= MOST_LIVE) {
                throw ApiException.of(ErrorCode.CONFLICT, Message.TOO_MANY_KEYS);
            }
            plans.room(teamId, "apiKeys", live);
            var id = Ids.next();
            keys.saveAndFlush(new ApiKey(id, teamId, name, secret.substring(0, SHOWN), Tokens.hash(secret),
                    wanted.toArray(String[]::new), rate, by, now, now.plus(input.expiresInDays(), ChronoUnit.DAYS)));
            record("integration.key_created", teamId, id,
                    Map.of("name", name, "permissions", List.copyOf(wanted)));
        });
        return secret;
    }

    /** A team's keys, those revoked or expired included, and what a new one may be given. */
    @Transactional(readOnly = true)
    public ApiKeyViews.Keys list(UUID teamId) {
        var caller = person();
        var now = clock.instant();
        var theirs = new HashMap<UUID, List<String>>();
        var items = keys.of(teamId).stream().map(row -> {
            var permissions = Arrays.asList(((String) row[3]).split(","));
            var expires = NativePage.moment(row[8]);
            var revoked = NativePage.moment(row[10]);
            String status = "active";
            if (revoked != null) {
                status = "revoked";
            } else if (!now.isBefore(expires)) {
                status = "expired";
            } else {
                var held = theirs.computeIfAbsent((UUID) row[5], maker -> roles.heldInTeam(maker, teamId));
                if (permissions.stream().noneMatch(held::contains)) {
                    status = "stopped";
                }
            }
            return new ApiKeyViews.Key((UUID) row[0], (String) row[1], (String) row[2], permissions,
                    ((Number) row[4]).intValue(), status, (String) row[6], NativePage.moment(row[7]), expires,
                    NativePage.moment(row[9]), revoked);
        }).toList();
        var held = roles.heldInTeam(caller, teamId);
        var may = held.contains(UPDATE);
        var offered = new ArrayList<ApiKeyViews.Permission>();
        roles.teamCatalogue().stream().filter(entry -> grantable.contains(entry.key()))
                .forEach(entry -> offered.add(new ApiKeyViews.Permission(entry.key(), entry.label(),
                        may && held.contains(entry.key()))));
        return new ApiKeyViews.Keys(items, offered);
    }

    /**
     * Ends a key at once. Whoever may make keys may end them, also while the team is archived: a key that has got out
     * must always be stoppable.
     */
    public void revoke(UUID teamId, UUID keyId) {
        var by = person();
        transaction.executeWithoutResult(status -> {
            teams.hold(teamId);
            if (!roles.heldInTeam(by, teamId).contains(UPDATE)) {
                throw ApiException.forbidden();
            }
            var key = keys.findById(keyId).filter(k -> k.teamId().equals(teamId) && k.revokedAt() == null)
                    .orElseThrow(ApiException::notFound);
            key.revoke(clock.instant(), by);
            record("integration.key_revoked", teamId, keyId, Map.of());
        });
    }

    private static ApiException invalid() {
        return ApiException.of(ErrorCode.UNAUTHORIZED, Message.KEY_NOT_VALID);
    }

    /**
     * Who a request with a key acts as, counted against the key's limit. Every reason a key does not work is answered
     * alike.
     */
    public Principal authenticate(String token) {
        var caller = RequestInfo.current().map(RequestInfo::network).orElse("unknown");
        if (limiter.reached(FAILURES, caller)) {
            throw ApiException.tooMany(Duration.ofMinutes(1));
        }
        var now = clock.instant();
        var found = transaction.execute(status -> keys.byHash(Tokens.hash(token)).filter(key -> key.works(now))
                .map(key -> {
                    var held = roles.heldInTeam(key.createdBy(), key.teamId());
                    var usable = Arrays.stream(key.permissions()).filter(held::contains).toList();
                    return usable.isEmpty() ? null : Principal.program(key.createdBy(),
                            new Principal.Key(key.id(), key.name(), key.teamId(), usable));
                }).orElse(null));
        if (found == null) {
            limiter.hit(FAILURES, caller);
            throw invalid();
        }
        features.require(IntegrationsModule.FLAG);
        var keyId = found.key().id();
        var rate = transaction.execute(status -> keys.findById(keyId).orElseThrow().ratePerMinute());
        limiter.hit(new RateLimit("api_key", rate, Duration.ofMinutes(1)), keyId.toString());
        plans.countRequest(found.key().teamId());
        transaction.executeWithoutResult(status -> keys.findById(keyId).ifPresent(key -> key.used(clock.instant())));
        return found;
    }
}
