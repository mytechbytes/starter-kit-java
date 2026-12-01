package com.mytechbytes.starterkit.auth.service;

import java.time.Clock;
import java.util.UUID;

import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.auth.entity.UserCredential;
import com.mytechbytes.starterkit.auth.repository.UserCredentialRepository;
import com.mytechbytes.starterkit.common.crypto.PasswordHasher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** What people sign in with. */
@Service
public class Passwords {

    private final UserCredentialRepository credentials;
    private final PasswordHasher hasher;
    private final AuditRecorder audit;
    private final TransactionTemplate transaction;
    private final Clock clock;

    Passwords(UserCredentialRepository credentials, PasswordHasher hasher, AuditRecorder audit,
            TransactionTemplate transaction, Clock clock) {
        this.credentials = credentials;
        this.hasher = hasher;
        this.audit = audit;
        this.transaction = transaction;
        this.clock = clock;
    }

    /** Hashes a new password. It is slow on purpose: do it before opening a transaction. */
    public String hash(String password) {
        if (!PasswordHasher.acceptable(password)) {
            throw new IllegalArgumentException("a password has 8 to 128 characters");
        }
        return hasher.hash(password);
    }

    /** Gives an account the password that {@link #hash} made. It does not ask for the old one: callers do. */
    @Transactional
    public void store(UUID userId, String hash) {
        var held = credentials.findById(userId);
        if (held.isPresent()) {
            held.get().change(hash, clock.instant());
        } else {
            credentials.save(new UserCredential(userId, hash, clock.instant()));
        }
        audit.record(AuditEntry.of(AuditEntry.Category.SECURITY, "password.set", "user", userId));
    }

    public void set(UUID userId, String password) {
        var hash = hash(password);
        transaction.executeWithoutResult(status -> store(userId, hash));
    }

    @Transactional(readOnly = true)
    public boolean has(UUID userId) {
        return credentials.findById(userId).isPresent();
    }

    /** Takes the password away, for an account that is being deleted. */
    @Transactional
    public void remove(UUID userId) {
        credentials.findById(userId).ifPresent(credentials::delete);
    }

    /** Whether the password is the account's. It takes as long for no account at all (null). */
    public boolean matches(UUID userId, String password) {
        var hash = userId == null ? null
                : credentials.findById(userId).map(UserCredential::passwordHash).orElse(null);
        return hasher.matches(password, hash);
    }
}
