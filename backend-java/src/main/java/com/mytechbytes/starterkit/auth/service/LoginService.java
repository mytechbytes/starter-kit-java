package com.mytechbytes.starterkit.auth.service;

import java.util.LinkedHashMap;
import java.util.Locale;

import com.mytechbytes.starterkit.auth.dto.AuthResult;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.ratelimit.RateLimit;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.security.dto.AuthMethod;
import com.mytechbytes.starterkit.users.dto.Account;
import com.mytechbytes.starterkit.users.service.EmailAddresses;
import com.mytechbytes.starterkit.users.service.UserService;
import org.springframework.stereotype.Service;

/** Signing in with an email address and password. */
@Service
public class LoginService {

    private final UserService users;
    private final Passwords passwords;
    private final SignIns signIns;
    private final AuthLimits limits;

    private final Humans humans;

    LoginService(UserService users, Passwords passwords, SignIns signIns, AuthLimits limits, Humans humans) {
        this.humans = humans;
        this.users = users;
        this.passwords = passwords;
        this.signIns = signIns;
        this.limits = limits;
    }

    private static ApiException wrongCredentials() {
        return ApiException.of(ErrorCode.INVALID_CREDENTIALS, Message.WRONG_CREDENTIALS);
    }

    /**
     * Failures lock the address for a while, whether or not it has an account, and the answers do not say which it is.
     */
    public AuthResult login(String email, String password, boolean remember, String link, String captcha) {
        var address = EmailAddresses.normalize(email);
        var problems = new LinkedHashMap<String, Message>();
        if (address.isEmpty()) {
            problems.put("email", Message.ENTER_VALID_EMAIL);
        }
        if (password == null || password.isEmpty()) {
            problems.put("password", Message.ENTER_PASSWORD);
        }
        if (!problems.isEmpty()) {
            throw ApiException.invalid(problems);
        }
        limits.hit(AuthLimits.LOGIN, AuthLimits.caller());
        var key = address.get().toLowerCase(Locale.ROOT);
        // Asked about alike whether or not the address has an account.
        var fromHere = new Humans.Counted(AuthLimits.ASK_AFTER_FAILURES, AuthLimits.caller());
        var forThis = new Humans.Counted(AuthLimits.ASK_AFTER_ACCOUNT_FAILURES, limits.subject(key));
        humans.requireAfter(Humans.SIGN_IN, captcha, fromHere, forThis);
        record Lock(RateLimit limit, String subject) {
        }
        var locks = new Lock[] {
                new Lock(AuthLimits.LOCK_FROM_ONE_ADDRESS, limits.subject(key, AuthLimits.caller())),
                new Lock(AuthLimits.LOCK_EVERYWHERE, limits.subject(key))};
        // Counted before the password is looked at: attempts made at once must not all slip under the limit.
        for (var lock : locks) {
            limits.hit(lock.limit(), lock.subject());
        }
        var account = users.findByEmail(address.get());
        if (!passwords.matches(account.map(Account::id).orElse(null), password)) {
            humans.count(fromHere, forThis);
            signIns.failed(account.map(Account::id).orElse(null), key, AuthMethod.PASSWORD, "wrong_credentials");
            throw wrongCredentials();
        }
        // The password was right, so those tries were not guesses.
        for (var lock : locks) {
            limits.reset(lock.limit(), lock.subject());
        }
        var found = account.orElseThrow();
        switch (found.status()) {
            case PENDING -> {
                signIns.failed(found.id(), key, AuthMethod.PASSWORD, "email_unverified");
                throw ApiException.of(ErrorCode.EMAIL_UNVERIFIED, Message.EMAIL_UNCONFIRMED);
            }
            case INVITED -> throw wrongCredentials();
            default -> {
                return signIns.complete(found, AuthMethod.PASSWORD, remember, key, link);
            }
        }
    }
}
