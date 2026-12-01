package com.mytechbytes.starterkit.integration.oauth;

/**
 * A person as a provider describes them. issuer and subject name the person for good; nothing else here does.
 * emailVerified means the provider vouches that the address is the person's.
 */
public record ExternalIdentity(String provider, String issuer, String subject, String email, boolean emailVerified,
        String firstName, String lastName) {

    public ExternalIdentity named(String first, String last) {
        return new ExternalIdentity(provider, issuer, subject, email, emailVerified, first, last);
    }
}
