package com.mytechbytes.starterkit.auth.service;

import java.time.Clock;
import java.util.Map;

import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.notifications.dto.Event;
import com.mytechbytes.starterkit.security.service.SessionService;
import com.mytechbytes.starterkit.users.dto.Account;
import com.mytechbytes.starterkit.users.dto.AccountStatus;
import com.mytechbytes.starterkit.users.service.UserService;
import com.mytechbytes.starterkit.auth.repository.EmailLinkRepository;
import com.mytechbytes.starterkit.auth.repository.PasswordResetRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Moves an account to the address whose link was followed. Always part of that change. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class EmailChanges {

    private final UserService users;
    private final PasswordResetRepository resets;
    private final EmailLinkRepository links;
    private final SessionService sessions;
    private final Outbound outbound;
    private final Clock clock;

    EmailChanges(UserService users, PasswordResetRepository resets, EmailLinkRepository links,
            SessionService sessions, Outbound outbound, Clock clock) {
        this.users = users;
        this.resets = resets;
        this.links = links;
        this.sessions = sessions;
        this.outbound = outbound;
        this.clock = clock;
    }

    /** {@code account} is as it was before the change. */
    void apply(Account account, String email) {
        // A registration never confirmed gives the address up: the person following the link has shown it is theirs.
        users.findByEmail(email)
                .filter(other -> !other.id().equals(account.id()) && other.status() == AccountStatus.PENDING)
                .ifPresent(other -> users.discardPending(other.id()));
        users.changeEmail(account.id(), email);
        // Links sent to the old address stop working.
        resets.endAll(account.id(), clock.instant());
        links.end(account.id(), EmailLinks.ADDRESS, clock.instant());
        links.end(account.id(), EmailLinks.RECOVERY, clock.instant());
        sessions.endOthers(account.id(), Principal.current().map(Principal::sessionId).orElse(null),
                SessionService.CREDENTIALS_CHANGED);
        outbound.tellAt(account, Event.EMAIL_CHANGED, Map.of("New", email));
    }
}
