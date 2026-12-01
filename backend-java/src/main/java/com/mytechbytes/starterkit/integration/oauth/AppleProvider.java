package com.mytechbytes.starterkit.integration.oauth;

import java.time.Clock;
import java.time.Duration;
import java.util.Date;
import java.util.Map;

import com.mytechbytes.starterkit.config.Settings;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.security.oauth2.jwt.Jwt;
import tools.jackson.databind.json.JsonMapper;

public class AppleProvider extends OidcProvider {

    private final Settings.AppleClient client;
    private final String address;
    private final Clock clock;

    public AppleProvider(Settings.AppleClient client, String address, JsonMapper json, Clock clock) {
        super(address, client.clientId(), json);
        this.client = client;
        this.address = address;
        this.clock = clock;
    }

    @Override
    public String key() {
        return "apple";
    }

    /** Apple's client secret is a short-lived token signed with the application's key. */
    @Override
    String clientSecret() {
        var now = clock.instant();
        var token = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(client.keyId()).build(),
                new JWTClaimsSet.Builder().issuer(client.teamId()).subject(client.clientId()).audience(address)
                        .issueTime(Date.from(now)).expirationTime(Date.from(now.plus(Duration.ofMinutes(5)))).build());
        try {
            token.sign(new ECDSASigner(client.privateKey()));
        } catch (JOSEException e) {
            throw new IllegalStateException("cannot sign with APPLE_PRIVATE_KEY", e);
        }
        return token.serialize();
    }

    @Override
    String scope() {
        return "openid email name";
    }

    /** Asking for the name or address requires the answer to be posted. */
    @Override
    Map<String, String> extra() {
        return Map.of("response_mode", "form_post");
    }

    @Override
    public boolean formPost() {
        return true;
    }

    @Override
    boolean emailVerified(Jwt token) {
        return isTrue(token.getClaim("email_verified"));
    }
}
