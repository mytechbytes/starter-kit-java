package com.mytechbytes.starterkit.auth.service;

import java.time.Clock;
import java.util.UUID;

import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.auth.repository.EmailLinkRepository;
import com.mytechbytes.starterkit.auth.repository.UserPasskeyRepository;
import com.mytechbytes.starterkit.security.service.FactorService;
import com.mytechbytes.starterkit.security.service.SessionService;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Leaves a recovered account with one way in, the password just chosen: whatever else signed in to it may be what was
 * lost, or what someone else holds.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class Takeover {

    private final Passwords passwords;
    private final Identities identities;
    private final UserPasskeyRepository passkeys;
    private final EmailLinkRepository links;
    private final FactorService factors;
    private final SessionService sessions;
    private final AuditRecorder audit;
    private final Clock clock;

    Takeover(Passwords passwords, Identities identities, UserPasskeyRepository passkeys, EmailLinkRepository links,
            FactorService factors, SessionService sessions, AuditRecorder audit, Clock clock) {
        this.passwords = passwords;
        this.identities = identities;
        this.passkeys = passkeys;
        this.links = links;
        this.factors = factors;
        this.sessions = sessions;
        this.audit = audit;
        this.clock = clock;
    }

    void takeOver(UUID userId, String passwordHash) {
        passwords.store(userId, passwordHash);
        identities.removeAll(userId);
        passkeys.removeAll(userId);
        for (var purpose : new String[] {EmailLinks.REGISTRATION, EmailLinks.ADDRESS, EmailLinks.CHANGE}) {
            links.end(userId, purpose, clock.instant());
        }
        factors.disable(userId);
        sessions.endAll(userId, SessionService.CREDENTIALS_CHANGED);
        audit.record(AuditEntry.of(AuditEntry.Category.SECURITY, "account.recovered", "user", userId));
    }
}
