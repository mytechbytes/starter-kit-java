package com.mytechbytes.starterkit.integration.captcha;

import java.util.Optional;

/** Makes sure a person, not a program, is asking. */
public interface HumanCheck {

    /** The answer does not show a person: wrong, used already, out of date or made for something else. */
    final class Failed extends Exception {
        public Failed() {
            super("the check that a person is there did not pass");
        }
    }

    /** The public key the screens show the check with; nothing where nobody is asked. */
    Optional<String> siteKey();

    /**
     * Confirms the answer a browser brought back for an action, such as "register", from an address (null if unknown).
     *
     * @throws Failed if it does not show a person
     * @throws java.io.IOException if it could not be checked
     */
    void verify(String answer, String action, String address) throws Exception;
}
