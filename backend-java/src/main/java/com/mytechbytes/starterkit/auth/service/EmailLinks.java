package com.mytechbytes.starterkit.auth.service;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.auth.entity.EmailLink;
import com.mytechbytes.starterkit.auth.repository.EmailLinkRepository;
import com.mytechbytes.starterkit.common.crypto.Tokens;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.notifications.dto.Channel;
import com.mytechbytes.starterkit.notifications.dto.Event;
import com.mytechbytes.starterkit.users.dto.Account;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** The links that confirm addresses, and the messages about them. */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class EmailLinks {

    static final String REGISTRATION = "register";
    static final String ADDRESS = "add";
    static final String CHANGE = "change";
    /** Moves an account to a new address for someone who cannot sign in; whoever follows it chooses a password. */
    static final String RECOVERY = "recover";
    private static final Duration LIFETIME = Duration.ofHours(24);

    private final EmailLinkRepository links;
    private final Outbound outbound;
    private final Clock clock;

    EmailLinks(EmailLinkRepository links, Outbound outbound, Clock clock) {
        this.links = links;
        this.outbound = outbound;
        this.clock = clock;
    }

    /** Replaces any earlier link of the same purpose and emails a new one. */
    void send(Account account, String email, String purpose) {
        var token = Tokens.next();
        var now = clock.instant();
        links.end(account.id(), purpose, now);
        links.save(new EmailLink(Ids.next(), account.id(), email, purpose, Tokens.hash(token), now, now.plus(LIFETIME)));
        var event = switch (purpose) {
            case REGISTRATION -> Event.VERIFY_REGISTRATION;
            case RECOVERY -> Event.ACCOUNT_RECOVERY;
            default -> Event.CONFIRM_EMAIL;
        };
        outbound.send(Channel.EMAIL, email, account.id(), event,
                Map.of("Name", account.displayName(), "Link", outbound.link("/verify-email", token)), LIFETIME, account);
    }

    /** A link nobody receives, so that an account shows a waiting change that cannot happen. */
    void unsent(UUID userId, String email) {
        var now = clock.instant();
        links.end(userId, CHANGE, now);
        links.save(new EmailLink(Ids.next(), userId, email, CHANGE, Tokens.hash(Tokens.next()), now,
                now.plus(LIFETIME)));
    }

    /** Tells the owner of an address that someone, perhaps they, tried to use it again. */
    void sendAccountExists(Account owner) {
        outbound.send(Channel.EMAIL, owner.email(), null, Event.ACCOUNT_EXISTS,
                Map.of("SignIn", outbound.link("/sign-in", null), "Reset", outbound.link("/forgot-password", null)),
                null, owner);
    }
}
