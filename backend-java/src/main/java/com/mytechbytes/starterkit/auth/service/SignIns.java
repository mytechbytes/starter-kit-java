package com.mytechbytes.starterkit.auth.service;

import java.time.Clock;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.auth.dto.AuthResult;
import com.mytechbytes.starterkit.auth.dto.Outcome;
import com.mytechbytes.starterkit.auth.repository.EmailLinkRepository;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.common.web.RequestInfo;
import com.mytechbytes.starterkit.features.service.FeatureFlags;
import com.mytechbytes.starterkit.integration.oauth.ExternalIdentity;
import com.mytechbytes.starterkit.notifications.dto.Event;
import com.mytechbytes.starterkit.security.dto.AuthMethod;
import com.mytechbytes.starterkit.security.dto.LoginAttempt;
import com.mytechbytes.starterkit.security.service.FactorService;
import com.mytechbytes.starterkit.security.service.SessionService;
import com.mytechbytes.starterkit.users.dto.Account;
import com.mytechbytes.starterkit.users.dto.AccountStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Takes someone who has proved who they are to a session: the one way in, whatever the method. */
@Service
public class SignIns {

    private static final Logger LOG = LoggerFactory.getLogger(SignIns.class);
    static final String LINK = "link";

    /** A provider waiting to be connected once a sign-in proves the account. */
    record PendingLink(UUID userId, ExternalIdentity identity) {
    }

    private final SessionService sessions;
    private final Identities identities;
    private final PendingStore pending;
    private final FeatureFlags features;
    private final EmailLinkRepository links;
    private final AuditRecorder audit;
    private final Outbound outbound;
    private final FactorService factors;
    private final Challenges challenges;
    private final TransactionTemplate transaction;
    private final Clock clock;

    SignIns(SessionService sessions, Identities identities, PendingStore pending, FeatureFlags features,
            EmailLinkRepository links, AuditRecorder audit, Outbound outbound, FactorService factors,
            Challenges challenges, TransactionTemplate transaction, Clock clock) {
        this.factors = factors;
        this.challenges = challenges;
        this.sessions = sessions;
        this.identities = identities;
        this.pending = pending;
        this.features = features;
        this.links = links;
        this.audit = audit;
        this.outbound = outbound;
        this.transaction = transaction;
        this.clock = clock;
    }

    static ApiException disabled() {
        return ApiException.of(ErrorCode.ACCOUNT_DISABLED, Message.ACCOUNT_DISABLED);
    }

    void failed(UUID userId, String identifier, AuthMethod method, String reason) {
        sessions.recordLogin(new LoginAttempt(userId, identifier, method, false, reason));
    }

    /** Refuses an account that may not be signed in to, noting the attempt where that says something. */
    void requireUsable(Account account, String identifier, AuthMethod method) {
        if (account.status() == AccountStatus.SUSPENDED || account.status() == AccountStatus.DEACTIVATED) {
            failed(account.id(), identifier, method, "account_disabled");
            throw disabled();
        }
        if (account.status() != AccountStatus.ACTIVE) {
            throw ApiException.unauthorized();
        }
    }

    /**
     * Takes someone who has proved who they are by one means to a session, or to the second step. {@code link} names a
     * provider waiting to be connected, if the person chose to connect it by signing in.
     */
    AuthResult complete(Account account, AuthMethod method, boolean remember, String identifier, String link) {
        requireUsable(account, identifier, method);
        var attempt = new Challenges.Attempt(account.id(), method, remember, identifier, link);
        if (factors.status(account.id()).enabled()) {
            return new AuthResult(Outcome.SECOND_STEP_REQUIRED, account.id(), null, challenges.keep(attempt));
        }
        return open(account, attempt, false);
    }

    /** Opens the session of an attempt whose every step has been taken. */
    AuthResult open(Account account, Challenges.Attempt attempt, boolean secondFactor) {
        var method = attempt.method();
        var tokens = transaction.execute(status -> Acting.as(account.id(), () -> {
            var made = sessions.start(account.id(), method, attempt.remember(), secondFactor);
            // Someone who can sign in does not need the account recovered: a link waiting for that stops working.
            links.end(account.id(), EmailLinks.RECOVERY, clock.instant());
            // Asked before this sign-in joins the history.
            warnOfNewDevice(account);
            sessions.recordLogin(new LoginAttempt(account.id(), attempt.identifier(), method, true, null));
            audit.record(new AuditEntry(AuditEntry.Category.SECURITY, "session.started", "session", made.sessionId(),
                    null, Map.of("method", method.stored(), "secondStep", secondFactor)));
            return made;
        }));
        if (attempt.link() != null && !attempt.link().isEmpty()) {
            // The person is signed in whatever happens to the connection.
            try {
                completeLink(account, attempt.link());
            } catch (RuntimeException e) {
                LOG.error("provider not connected: {}", e.getClass().getSimpleName());
            }
        }
        return new AuthResult(Outcome.SIGNED_IN, account.id(), tokens, null);
    }

    private void warnOfNewDevice(Account account) {
        sessions.unfamiliarDevice(account.id()).ifPresent(device -> {
            var address = RequestInfo.current().map(request -> request.address() == null ? null
                    : request.address().getHostAddress()).orElse(null);
            outbound.tell(account.id(), Event.NEW_SIGN_IN, Map.of("Device", device,
                    "Address", address == null ? "unknown" : address,
                    "Time", DateTimeFormatter.ISO_INSTANT.format(clock.instant().truncatedTo(ChronoUnit.SECONDS))),
                    "");
        });
    }

    /** Connects a waiting provider to the account that has just proved to be the one it waits for. */
    private void completeLink(Account account, String token) {
        var waiting = pending.take(LINK, token, PendingLink.class);
        // Nothing is connected for another account, or for a way of signing in switched off meanwhile.
        if (waiting.isEmpty() || !waiting.get().userId().equals(account.id())
                || !features.enabled(FeatureFlags.SOCIAL_SIGN_IN)) {
            return;
        }
        try {
            transaction.executeWithoutResult(status -> identities.attach(account, waiting.get().identity()));
        } catch (Identities.Taken e) {
            // connected meanwhile
        }
    }
}
