package com.mytechbytes.starterkit.auth.service;

import java.time.Duration;
import java.util.Map;

import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.security.service.SessionService;
import com.mytechbytes.starterkit.users.dto.Account;
import com.mytechbytes.starterkit.users.dto.AccountStatus;
import com.mytechbytes.starterkit.users.service.UserService;
import org.springframework.stereotype.Component;

/**
 * Asks, before a sensitive change, that the person at the keyboard is still the account's: by the password, or for an
 * account without one by having signed in a few minutes ago. A session someone else got hold of is then not enough to
 * take the account.
 */
@Component
class Reauth {

    /** How long after signing in a person without a password may make sensitive changes. */
    private static final Duration RECENT = Duration.ofMinutes(10);

    /** The caller's account and session. */
    record Caller(Account account, Principal principal) {
    }

    private final UserService users;
    private final Passwords passwords;
    private final SessionService sessions;
    private final AuthLimits limits;

    Reauth(UserService users, Passwords passwords, SessionService sessions, AuthLimits limits) {
        this.users = users;
        this.passwords = passwords;
        this.sessions = sessions;
        this.limits = limits;
    }

    /** The caller, who must be signed in to an account in use. */
    Caller own() {
        var principal = Principal.current().orElseThrow(ApiException::unauthorized);
        var account = users.find(principal.userId()).filter(a -> a.status() == AccountStatus.ACTIVE)
                .orElseThrow(ApiException::unauthorized);
        return new Caller(account, principal);
    }

    boolean recentlySignedIn(Principal principal) {
        return sessions.startedWithin(principal.sessionId(), RECENT);
    }

    void confirm(Caller caller, String password) {
        var id = caller.account().id();
        if (!passwords.has(id)) {
            if (!recentlySignedIn(caller.principal())) {
                throw ApiException.of(ErrorCode.REAUTHENTICATION_REQUIRED, Message.CONFIRM_BY_SIGNING_IN);
            }
            return;
        }
        if (password == null || password.isEmpty()) {
            throw ApiException.invalid(Map.of("currentPassword", Message.ENTER_CURRENT_PASSWORD),
                    Message.ENTER_CURRENT_PASSWORD);
        }
        limits.hit(AuthLimits.REAUTH, id.toString());
        if (!passwords.matches(id, password)) {
            throw ApiException.invalid(Map.of("currentPassword", Message.NOT_CURRENT_PASSWORD),
                    Message.NOT_CURRENT_PASSWORD);
        }
        limits.reset(AuthLimits.REAUTH, id.toString());
    }

    /** {@link #own} followed by {@link #confirm}. */
    Caller proven(String password) {
        var caller = own();
        confirm(caller, password);
        return caller;
    }
}
