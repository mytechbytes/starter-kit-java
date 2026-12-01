package com.mytechbytes.starterkit.integration.captcha;

import java.util.Optional;

/** Nobody is asked. */
public class NoHumanCheck implements HumanCheck {

    @Override
    public Optional<String> siteKey() {
        return Optional.empty();
    }

    @Override
    public void verify(String answer, String action, String address) {
        // nothing to confirm
    }
}
