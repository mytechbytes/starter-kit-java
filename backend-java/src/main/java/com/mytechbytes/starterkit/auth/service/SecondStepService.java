package com.mytechbytes.starterkit.auth.service;

import com.mytechbytes.starterkit.auth.dto.AuthResult;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.security.service.FactorException;
import com.mytechbytes.starterkit.security.service.FactorService;
import org.springframework.stereotype.Service;

/** The second step of signing in, with a code from the authenticator app or a recovery code. */
@Service
public class SecondStepService {

    private final Challenges challenges;
    private final FactorService factors;
    private final PasskeyStore passkeys;
    private final SignIns signIns;
    private final AuthLimits limits;

    SecondStepService(Challenges challenges, FactorService factors, PasskeyStore passkeys, SignIns signIns,
            AuthLimits limits) {
        this.challenges = challenges;
        this.factors = factors;
        this.passkeys = passkeys;
        this.signIns = signIns;
        this.limits = limits;
    }

    /** Whether the sign-in waiting under a token can take its second step with a passkey. */
    public boolean withPasskey(String token) {
        var waiting = challenges.waiting(token);
        return passkeys.usable() && !passkeys.of(waiting.userId()).isEmpty();
    }

    public AuthResult complete(String token, String code) {
        var waiting = challenges.waiting(token);
        // And one account only so many, however often the first step is repeated.
        limits.hit(AuthLimits.FACTOR_TRIES, waiting.userId().toString());
        challenges.countTry(token);
        var account = challenges.account(waiting);
        signIns.requireUsable(account, waiting.identifier(), waiting.method());
        try {
            Acting.as(account.id(), () -> factors.verify(account.id(), code));
        } catch (FactorException e) {
            // Turned off since the first step: the first step still stands.
            if (e.reason() != FactorException.Reason.NOT_ON) {
                signIns.failed(account.id(), waiting.identifier(), waiting.method(), "wrong_second_step");
                throw ApiException.field(ErrorCode.INVALID_CODE, "code", Message.WRONG_SECOND_STEP);
            }
        }
        return signIns.open(account, challenges.take(token), true);
    }
}
