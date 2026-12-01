package com.mytechbytes.starterkit.auth.service;

import java.time.Clock;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.auth.dto.Connection;
import com.mytechbytes.starterkit.auth.entity.UserIdentity;
import com.mytechbytes.starterkit.auth.repository.UserIdentityRepository;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.common.id.Rows;
import com.mytechbytes.starterkit.integration.oauth.ExternalIdentity;
import com.mytechbytes.starterkit.notifications.dto.Event;
import com.mytechbytes.starterkit.users.dto.Account;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The providers connected to accounts. */
@Service
@Transactional
public class Identities {

    /** The identity, or its kind for this account, is connected already. */
    static final class Taken extends RuntimeException {
        Taken() {
            super("the identity is connected already");
        }
    }

    private static final Map<String, String> NAMES = Map.of("google", "Google", "microsoft", "Microsoft", "apple", "Apple");

    private final UserIdentityRepository identities;
    private final AuditRecorder audit;
    private final Outbound outbound;
    private final Clock clock;

    Identities(UserIdentityRepository identities, AuditRecorder audit, Outbound outbound, Clock clock) {
        this.identities = identities;
        this.audit = audit;
        this.outbound = outbound;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    Optional<UserIdentity> find(ExternalIdentity external) {
        return identities.find(external.issuer(), external.subject());
    }

    static String nameOf(String provider) {
        return NAMES.getOrDefault(provider, provider);
    }

    @Transactional(readOnly = true)
    List<Connection> list(UUID userId) {
        return identities.of(userId).stream()
                .map(i -> new Connection(i.provider(), i.email(), i.createdAt(), i.lastUsedAt())).toList();
    }

    boolean remove(UUID userId, String provider) {
        return identities.remove(userId, provider) > 0;
    }

    void removeAll(UUID userId) {
        identities.removeAll(userId);
    }

    void used(ExternalIdentity external) {
        identities.find(external.issuer(), external.subject())
                .ifPresent(found -> found.used(external.email(), external.emailVerified(), clock.instant()));
    }

    void add(Account account, ExternalIdentity external) {
        try {
            identities.saveAndFlush(new UserIdentity(Ids.next(), account.id(), external.provider(), external.issuer(),
                    external.subject(), external.email(), external.emailVerified(), clock.instant()));
        } catch (DataIntegrityViolationException e) {
            var rule = Rows.brokenRule(e).orElse("");
            if (rule.startsWith("user_identities_")) {
                throw new Taken();
            }
            throw e;
        }
    }

    /** Connects an identity to an account that exists, and tells its owner. */
    void attach(Account account, ExternalIdentity external) {
        Acting.as(account.id(), () -> {
            add(account, external);
            audit.record(new AuditEntry(AuditEntry.Category.SECURITY, "identity.connected", "user", account.id(), null,
                    Map.of("provider", external.provider())));
            outbound.tell(account.id(), Event.IDENTITY_CONNECTED,
                    Map.of("Provider", NAMES.getOrDefault(external.provider(), external.provider())), "");
        });
    }
}
