package com.mytechbytes.starterkit.security.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.admin.service.PlatformSettings;
import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.crypto.Keys;
import com.mytechbytes.starterkit.common.crypto.Tokens;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.common.web.RequestInfo;
import com.mytechbytes.starterkit.notifications.dto.Event;
import com.mytechbytes.starterkit.notifications.service.Notifier;
import com.mytechbytes.starterkit.security.dto.AuthMethod;
import com.mytechbytes.starterkit.security.dto.LoginAttempt;
import com.mytechbytes.starterkit.security.dto.SessionInfo;
import com.mytechbytes.starterkit.security.dto.SessionTokens;
import com.mytechbytes.starterkit.security.entity.LoginHistory;
import com.mytechbytes.starterkit.security.entity.RefreshToken;
import com.mytechbytes.starterkit.security.entity.UserSession;
import com.mytechbytes.starterkit.security.repository.LoginHistoryRepository;
import com.mytechbytes.starterkit.security.repository.RefreshTokenRepository;
import com.mytechbytes.starterkit.security.repository.UserSessionRepository;
import com.mytechbytes.starterkit.users.dto.AccountStatus;
import com.mytechbytes.starterkit.users.service.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** What happens after someone has proved who they are: sessions, the tokens that hold them, and sign-in history. */
@Service
public class SessionService {

    private static final Logger LOG = LoggerFactory.getLogger(SessionService.class);

    /** How long an access token is accepted without asking for a new one. */
    public static final Duration ACCESS_LIFETIME = Duration.ofMinutes(10);
    /** How long "remember me" keeps someone signed in. */
    public static final Duration REMEMBERED_LIFETIME = Duration.ofDays(30);
    /** Ends any other session, however busy. */
    static final Duration SESSION_LIFETIME = Duration.ofHours(24);
    /** Use of a replaced refresh token this soon is taken for two tabs refreshing together, not a stolen copy. */
    static final Duration REUSE_GRACE = Duration.ofSeconds(10);
    /** How often activity is written down at most. */
    private static final Duration TOUCH_EVERY = Duration.ofMinutes(1);

    public static final String SIGNED_OUT = "signed_out";
    public static final String SIGNED_OUT_EVERYWHERE = "signed_out_everywhere";
    public static final String PASSWORD_RESET = "password_reset";
    public static final String CREDENTIALS_CHANGED = "credentials_changed";
    static final String REVOKED = "revoked";
    static final String IDLE = "idle";
    static final String TOKEN_REUSE = "token_reuse";
    public static final String ACCOUNT_UNAVAILABLE = "account_unavailable";
    public static final String ENDED_BY_ADMINISTRATOR = "ended_by_administrator";

    private final UserSessionRepository sessions;
    private final RefreshTokenRepository tokens;
    private final LoginHistoryRepository history;
    private final Revocations revocations;
    private final AccessTokens access;
    private final UserService users;
    private final PlatformSettings platform;
    private final AuditRecorder audit;
    private final Notifier notifier;
    private final Keys keys;
    private final Clock clock;
    private final TransactionTemplate transaction;
    // Asked for when first needed: who may view whom is the administration's to say, which itself ends sessions.
    private final ObjectProvider<Supporters> supporters;

    SessionService(UserSessionRepository sessions, RefreshTokenRepository tokens, LoginHistoryRepository history,
            Revocations revocations, AccessTokens access, UserService users, PlatformSettings platform,
            AuditRecorder audit, Notifier notifier, Keys keys, Clock clock, TransactionTemplate transaction,
            ObjectProvider<Supporters> supporters) {
        this.supporters = supporters;
        this.sessions = sessions;
        this.tokens = tokens;
        this.history = history;
        this.revocations = revocations;
        this.access = access;
        this.users = users;
        this.platform = platform;
        this.audit = audit;
        this.notifier = notifier;
        this.keys = keys;
        this.clock = clock;
        this.transaction = transaction;
    }

    /** Opens a session for someone whose identity is established. It checks nothing about them: the caller has. */
    @Transactional
    public SessionTokens start(UUID userId, AuthMethod method, boolean remember, boolean secondFactor) {
        var request = RequestInfo.current();
        var agent = request.map(RequestInfo::userAgent).orElse(null);
        var device = Device.describe(agent);
        var now = clock.instant();
        var session = sessions.saveAndFlush(new UserSession(Ids.next(), userId, method.stored(), remember,
                request.map(RequestInfo::address).orElse(null), agent, device.browser(), device.os(), device.kind(), now,
                now.plus(remember ? REMEMBERED_LIFETIME : SESSION_LIFETIME), secondFactor));
        var refresh = newRefreshToken(session, null);
        users.touchActive(userId);
        return tokensFor(session, refresh);
    }

    private String newRefreshToken(UserSession session, UUID previous) {
        var token = Tokens.next();
        tokens.saveAndFlush(new RefreshToken(Ids.next(), session.id(), Tokens.hash(token), previous, clock.instant(),
                session.expiresAt()));
        return token;
    }

    /** Zero for a remembered session, which may be left unused. */
    private Duration idleTimeout(UserSession session) {
        return session.remember() ? Duration.ZERO : platform.sessionTimeout();
    }

    private SessionTokens tokensFor(UserSession session, String refresh) {
        var lifetime = ACCESS_LIFETIME;
        var idle = idleTimeout(session);
        // Someone idle must come back for a new token within the time allowed, where it is refused.
        if (idle.isPositive() && idle.compareTo(lifetime) < 0) {
            lifetime = idle;
        }
        var expires = clock.instant().plus(lifetime);
        if (session.expiresAt().isBefore(expires)) {
            expires = session.expiresAt();
        }
        return new SessionTokens(session.id(), access.sign(session.userId(), session.id(), expires), expires, refresh,
                session.expiresAt(), session.remember());
    }

    /**
     * Exchanges a refresh token for new tokens; nothing where the token holds no sign-in. Each token works once: using
     * a replaced one again ends the session, as one of the two holders must be a thief.
     */
    public Optional<SessionTokens> refresh(String token) {
        // Whatever ends the session is committed, so that the end is kept although the caller is refused.
        return transaction.execute(status -> {
            var found = tokens.lockByHash(Tokens.hash(token));
            if (found.isEmpty()) {
                return Optional.<SessionTokens>empty();
            }
            var stored = found.get();
            var session = sessions.findById(stored.sessionId()).orElseThrow();
            var now = clock.instant();
            if (!session.runs(now) || !now.isBefore(stored.expiresAt())) {
                return Optional.<SessionTokens>empty();
            }
            var account = users.find(session.userId());
            if (account.isEmpty() || account.get().status() != AccountStatus.ACTIVE) {
                revoke(session, ACCOUNT_UNAVAILABLE);
                return Optional.<SessionTokens>empty();
            }
            if (stored.usedAt() != null) {
                if (Duration.between(stored.usedAt(), now).compareTo(REUSE_GRACE) <= 0) {
                    // The newer token is already on its way to the browser: give only a new access token.
                    return Optional.of(tokensFor(session, null));
                }
                revoke(session, TOKEN_REUSE);
                asUser(session.userId(), () -> audit.record(AuditEntry.of(AuditEntry.Category.SECURITY,
                        "session.reuse_detected", "session", session.id())));
                notifier.notify(Event.SESSION_REUSED, session.userId(), Map.of(), "/settings/security");
                return Optional.<SessionTokens>empty();
            }
            var idle = idleTimeout(session);
            // Activity is written down at most once a minute, so the last note may be that old.
            if (idle.isPositive() && Duration.between(session.lastActiveAt(), now).compareTo(idle.plus(TOUCH_EVERY)) > 0) {
                revoke(session, IDLE);
                return Optional.<SessionTokens>empty();
            }
            stored.use(now);
            tokens.flush(); // one token of a session is unused at a time
            var next = newRefreshToken(session, stored.id());
            session.touch(now);
            return Optional.of(tokensFor(session, next));
        });
    }

    /** Runs something as a person, so that the record names them. */
    private static void asUser(UUID userId, Runnable what) {
        var before = SecurityContextHolder.getContext();
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(
                new Principal(userId, null), null, java.util.List.of()));
        SecurityContextHolder.setContext(context);
        try {
            what.run();
        } finally {
            SecurityContextHolder.setContext(before);
        }
    }

    /** Who an access token belongs to, if its session still runs. */
    public Optional<Principal> identify(String token) {
        // The token of a view is not a sign-in: it works only where it is asked for as a view.
        var principal = access.read(token).filter(claims -> !claims.view()).map(AccessTokens.Claims::who);
        if (principal.isEmpty()) {
            return Optional.empty();
        }
        var who = principal.get();
        boolean ended;
        try {
            ended = revocations.revoked(who.sessionId());
        } catch (RuntimeException e) {
            // The quick answer cannot be had: ask the database. Never assume a session runs.
            LOG.warn("checking the session in the database: {}", e.getClass().getSimpleName());
            ended = !running(who.sessionId());
        }
        if (ended) {
            return Optional.empty();
        }
        note(who);
        return principal;
    }

    /**
     * Who a view's token belongs to, while the view holds. Everything is read afresh each time: such a view is rare,
     * and must stop the moment any reason for it does.
     */
    public Optional<Principal> identifyView(String token) {
        var claims = access.read(token).filter(AccessTokens.Claims::view);
        if (claims.isEmpty()) {
            return Optional.empty();
        }
        var named = claims.get().who();
        var session = sessions.findById(named.sessionId()).filter(found -> found.viewerId() != null
                && found.userId().equals(named.userId()) && found.runs(clock.instant()));
        if (session.isEmpty() || !running(session.get().viewerSessionId())
                || !supporters.getObject().mayView(session.get().viewerId(), named.userId())) {
            return Optional.empty();
        }
        var viewer = new Principal.Viewer(session.get().viewerId(), session.get().viewerSessionId(),
                session.get().expiresAt());
        // The one looking is at work, and the person looked at is not: only the former's activity is noted.
        note(new Principal(viewer.userId(), viewer.sessionId()));
        return Optional.of(Principal.viewing(named.userId(), named.sessionId(), viewer));
    }

    /** Writes down that a session is in use. Failing to is not worth refusing the request for. */
    private void note(Principal who) {
        try {
            if (revocations.firstSight(who.sessionId(), TOUCH_EVERY)) {
                transaction.executeWithoutResult(status -> {
                    sessions.findById(who.sessionId()).ifPresent(session -> session.touch(clock.instant()));
                    users.touchActive(who.userId());
                });
            }
        } catch (RuntimeException e) {
            LOG.warn("session activity not saved: {}", e.getClass().getSimpleName());
        }
    }

    /** The quick mark is made inside the transaction: ending a session takes full effect or reports that it did not. */
    private void revoke(UserSession session, String reason) {
        session.revoke(clock.instant(), reason);
        revocations.mark(session.id(), ACCESS_LIFETIME.plusMinutes(1));
    }

    /** Ends the session an access or refresh token belongs to; either may be absent or stale. */
    @Transactional
    public void end(String accessToken, String refreshToken) {
        var named = access.read(accessToken).map(AccessTokens.Claims::who);
        if (named.isPresent()) {
            sessions.findById(named.get().sessionId()).ifPresent(session -> revoke(session, SIGNED_OUT));
            return;
        }
        if (refreshToken != null && !refreshToken.isEmpty()) {
            tokens.lockByHash(Tokens.hash(refreshToken)).flatMap(stored -> sessions.findById(stored.sessionId()))
                    .ifPresent(session -> revoke(session, SIGNED_OUT));
        }
    }

    /** Ends every session of a user. */
    @Transactional
    public void endAll(UUID userId, String reason) {
        var ended = sessions.notEndedOf(userId);
        ended.forEach(session -> revoke(session, reason));
        audit.record(new AuditEntry(AuditEntry.Category.SECURITY, "sessions.ended", "user", userId, null,
                Map.of("reason", reason, "count", ended.size())));
    }

    /** Ends every session of a user but one. */
    @Transactional
    public void endOthers(UUID userId, UUID keep, String reason) {
        sessions.notEndedOf(userId).stream().filter(session -> !session.id().equals(keep))
                .forEach(session -> revoke(session, reason));
    }

    /** Ends one of a person's sessions. False if it is not theirs or is over. */
    @Transactional
    public boolean revokeOwn(UUID userId, UUID sessionId) {
        var session = sessions.findById(sessionId)
                .filter(found -> found.userId().equals(userId) && !found.revoked());
        session.ifPresent(found -> {
            revoke(found, REVOKED);
            audit.record(AuditEntry.of(AuditEntry.Category.SECURITY, "session.revoked", "session", sessionId));
        });
        return session.isPresent();
    }

    /**
     * Where an account is signed in now, marking {@code current}. A session left idle too long is not listed: it
     * cannot be used again.
     */
    @Transactional(readOnly = true)
    public List<SessionInfo> list(UUID userId, UUID current) {
        var now = clock.instant();
        return sessions.running(userId, now).stream().filter(session -> {
            var idle = idleTimeout(session);
            return !idle.isPositive()
                    || Duration.between(session.lastActiveAt(), now).compareTo(idle.plus(TOUCH_EVERY)) <= 0;
        }).map(session -> new SessionInfo(session.id(), session.id().equals(current), session.authMethod(),
                session.browser(), session.os(), session.device(),
                session.ip() == null ? "" : session.ip().getHostAddress(), session.remember(), session.createdAt(),
                session.lastActiveAt())).toList();
    }

    /** Whether a session still runs and began within the time given. */
    @Transactional(readOnly = true)
    public boolean startedWithin(UUID sessionId, Duration time) {
        var now = clock.instant();
        return sessionId != null && sessions.findById(sessionId)
                .map(s -> !s.revoked() && Duration.between(s.createdAt(), now).compareTo(time) <= 0).orElse(false);
    }

    /** Ends and forgets everything about a user's sessions and sign-ins. */
    @Transactional
    public void erase(UUID userId) {
        endAll(userId, ACCOUNT_UNAVAILABLE);
        sessions.removeAll(userId);
        history.removeAll(userId);
    }

    @Transactional
    public void recordLogin(LoginAttempt attempt) {
        var request = RequestInfo.current();
        var hash = attempt.identifier() == null || attempt.identifier().isEmpty() ? null
                : keys.mac("identifier", attempt.identifier());
        history.save(new LoginHistory(Ids.next(), attempt.userId(), hash, attempt.method().stored(), attempt.success(),
                attempt.reason(), request.map(RequestInfo::address).orElse(null),
                request.map(RequestInfo::userAgent).orElse(null), clock.instant()));
    }

    /** The device calling, if the account has signed in before and never with it. */
    @Transactional(readOnly = true)
    public Optional<String> unfamiliarDevice(UUID userId) {
        var before = history.successfulAgents(userId, Limit.of(50));
        var here = Device.describe(RequestInfo.current().map(RequestInfo::userAgent).orElse(null)).label();
        return before.isEmpty() || before.stream().anyMatch(agent -> Device.describe(agent).label().equals(here))
                ? Optional.empty() : Optional.of(here);
    }

    @Transactional(readOnly = true)
    public boolean running(UUID sessionId) {
        Instant now = clock.instant();
        return sessions.findById(sessionId).map(session -> session.runs(now)).orElse(false);
    }

    /**
     * Remembers which team a session is looking at. It is a convenience for screens and gives no access: the caller
     * checks that the person belongs to the team.
     */
    @Transactional
    public void setActiveTeam(UUID sessionId, UUID teamId) {
        sessions.findById(sessionId).ifPresent(session -> session.activeTeam(teamId));
    }

    /** The team the session last switched to, if any. */
    @Transactional(readOnly = true)
    public Optional<UUID> activeTeam(UUID sessionId) {
        return sessions.findById(sessionId).map(UserSession::activeTeamId);
    }
}
