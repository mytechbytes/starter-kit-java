package com.mytechbytes.starterkit.auth.service;

import java.util.Optional;

import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.ratelimit.RateLimit;
import com.mytechbytes.starterkit.common.ratelimit.RateLimiter;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.common.web.RequestInfo;
import com.mytechbytes.starterkit.integration.captcha.HumanCheck;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Makes sure a person, not a program, is asking: joining always, and the other ways in once they have been tried
 * repeatedly. Asks nothing unless a check is set up.
 */
@Component
public class Humans {

    private static final Logger LOG = LoggerFactory.getLogger(Humans.class);

    /** What a person is asked to confirm they are one for. The screen's check is made for one and passes no other. */
    static final String REGISTER = "register";
    static final String SIGN_IN = "sign_in";
    static final String EMAIL = "email";
    static final String CODE = "phone_code";

    /** One thing counted towards asking. */
    record Counted(RateLimit limit, String subject) {
    }

    private final HumanCheck check;
    private final RateLimiter limiter;

    Humans(HumanCheck check, RateLimiter limiter) {
        this.check = check;
        this.limiter = limiter;
    }

    /** The public key the screens show the check with; nothing where nobody is asked. */
    public Optional<String> siteKey() {
        return check.siteKey();
    }

    private boolean asking() {
        return check.siteKey().isPresent();
    }

    /**
     * Refuses a request that does not show that a person makes it. Where the check cannot be made, it is refused too:
     * what it protects against does not wait.
     */
    void require(String action, String answer) {
        if (!asking()) {
            return;
        }
        if (answer == null || answer.isEmpty()) {
            throw ApiException.of(ErrorCode.CAPTCHA_REQUIRED, Message.CONFIRM_PERSON);
        }
        try {
            var address = RequestInfo.current().map(request -> request.address() == null ? null
                    : request.address().getHostAddress()).orElse(null);
            check.verify(answer, action, address);
        } catch (HumanCheck.Failed e) {
            throw ApiException.of(ErrorCode.CAPTCHA_REQUIRED, Message.PERSON_NOT_SHOWN);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw ApiException.of(ErrorCode.PROVIDER_UNAVAILABLE, Message.PERSON_UNCHECKED);
        } catch (Exception e) {
            LOG.error("could not check a captcha: {}", e.getMessage());
            throw ApiException.of(ErrorCode.PROVIDER_UNAVAILABLE, Message.PERSON_UNCHECKED);
        }
    }

    /** Asks only once a limit has been reached. */
    void requireAfter(String action, String answer, Counted... tried) {
        if (!asking()) {
            return;
        }
        for (var one : tried) {
            if (limiter.reached(one.limit(), one.subject())) {
                require(action, answer);
                return;
            }
        }
    }

    /** Notes one more try towards asking. */
    void count(Counted... tried) {
        if (asking()) {
            for (var one : tried) {
                limiter.tryHit(one.limit(), one.subject());
            }
        }
    }

    /** A request that sends something: counted, and asked about once there have been several. */
    void messageAsked(String action, String answer) {
        var from = new Counted(AuthLimits.ASK_AFTER_MESSAGES, AuthLimits.caller());
        requireAfter(action, answer, from);
        count(from);
    }
}
