package com.mytechbytes.starterkit.security.service;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.common.web.RequestInfo;
import com.mytechbytes.starterkit.security.dto.SessionTokens;
import com.mytechbytes.starterkit.security.entity.UserSession;
import com.mytechbytes.starterkit.security.repository.UserSessionRepository;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Views of someone else's account: a session of the account looked at which names who is looking. It stands only while
 * the sign-in it was started from does, and while the one looking may still do so.
 */
@Service
public class SupportSessions {

    /** Ends a view, at the latest. */
    private static final Duration LIFETIME = Duration.ofMinutes(30);
    private static final String ENDED = "support_ended";

    private final UserSessionRepository sessions;
    private final AccessTokens access;
    private final AuditRecorder audit;
    private final TransactionTemplate transaction;
    private final Clock clock;

    SupportSessions(UserSessionRepository sessions, AccessTokens access, AuditRecorder audit,
            TransactionTemplate transaction, Clock clock) {
        this.sessions = sessions;
        this.access = access;
        this.audit = audit;
        this.transaction = transaction;
        this.clock = clock;
    }

    /** Opens a view of an account for the caller. It checks nothing about either: whoever calls it has. */
    @Transactional(propagation = Propagation.MANDATORY)
    public SessionTokens start(UUID userId) {
        var viewer = Principal.current().filter(p -> p.viewer() == null)
                .orElseThrow(ApiException::unauthorized);
        var request = RequestInfo.current();
        var agent = request.map(RequestInfo::userAgent).orElse(null);
        var device = Device.describe(agent);
        var now = clock.instant();
        var expires = now.plus(LIFETIME);
        var session = UserSession.view(Ids.next(), userId, request.map(RequestInfo::address).orElse(null), agent,
                device.browser(), device.os(), device.kind(), now, expires, viewer.userId(), viewer.sessionId());
        sessions.saveAndFlush(session);
        return new SessionTokens(session.id(), access.signView(userId, session.id(), expires), expires, null, null,
                false);
    }

    /** Ends the view a token belongs to. A token that holds nothing ends nothing. */
    public void end(String token) {
        access.read(token).filter(AccessTokens.Claims::view).ifPresent(claims ->
                transaction.executeWithoutResult(status -> sessions.findById(claims.who().sessionId())
                        .filter(session -> session.viewerId() != null && session.runs(clock.instant()))
                        .ifPresent(session -> {
                            session.revoke(clock.instant(), ENDED);
                            // Recorded as the one who was looking, whoever the request seems to come from.
                            as(session.viewerId(), () -> audit.record(new AuditEntry(AuditEntry.Category.ADMIN,
                                    "support.ended", "user", session.userId(), null, Map.of())));
                        })));
    }

    private static void as(UUID userId, Runnable what) {
        var before = SecurityContextHolder.getContext();
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(
                new UsernamePasswordAuthenticationToken(new Principal(userId, null), null, java.util.List.of()));
        SecurityContextHolder.setContext(context);
        try {
            what.run();
        } finally {
            SecurityContextHolder.setContext(before);
        }
    }
}
