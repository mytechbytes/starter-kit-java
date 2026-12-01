package com.mytechbytes.starterkit.integration.oauth;

import java.net.URI;

/** A provider reached over OpenID Connect (authorization code with PKCE and a nonce). One strategy for each. */
public interface IdentityProvider {

    /** What a visit is started with. */
    record Departure(String state, String nonce, String verifier, String redirect) {
    }

    /** What came back, with what the visit was started with. */
    record Answer(String code, String nonce, String verifier, String redirect) {
    }

    /** The provider's answer cannot be believed, or it could not be reached. */
    final class Refused extends RuntimeException {
        public Refused(String why) {
            super(why);
        }
    }

    /** "google", "microsoft" or "apple". */
    String key();

    /** Where to send the browser. */
    URI authorizationUrl(Departure departure);

    /** Turns the code the browser brought back into a checked identity. */
    ExternalIdentity exchange(Answer answer);

    /** Whether the provider answers with a cross-site form submission. */
    default boolean formPost() {
        return false;
    }
}
