package com.mytechbytes.starterkit;

import java.util.Optional;

import com.mytechbytes.starterkit.integration.captcha.HumanCheck;

/** Stands for the check that a person is asking: off unless a test switches it on. */
class Doorkeeper implements HumanCheck {

    volatile boolean asking;

    @Override
    public Optional<String> siteKey() {
        return asking ? Optional.of("site-key-for-tests") : Optional.empty();
    }

    @Override
    public void verify(String answer, String action, String address) throws Exception {
        if (answer.equals("unreachable")) {
            throw new java.io.IOException("the check cannot be reached");
        }
        // An answer made for one form passes no other.
        if (!answer.equals("human:" + action)) {
            throw new Failed();
        }
    }
}
