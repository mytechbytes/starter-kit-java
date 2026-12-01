package com.mytechbytes.starterkit.security.service;

import java.text.ParseException;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.crypto.Keys;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.stereotype.Component;

/**
 * Makes and checks access tokens. They carry who and which session, and nothing else: permissions are read when needed.
 */
@Component
public class AccessTokens {

    private static final String ISSUER = "starterkit";

    private final byte[] key;
    private final Clock clock;

    AccessTokens(Keys keys, Clock clock) {
        this.key = keys.derive("access-token");
        this.clock = clock;
    }

    /** What a token names. view says it is for looking at someone's account, not a sign-in to it. */
    public record Claims(Principal who, boolean view) {
    }

    public String sign(UUID userId, UUID sessionId, Instant expires) {
        return sign(userId, sessionId, expires, false);
    }

    /** The token of a view of someone else's account. */
    String signView(UUID userId, UUID sessionId, Instant expires) {
        return sign(userId, sessionId, expires, true);
    }

    private String sign(UUID userId, UUID sessionId, Instant expires, boolean view) {
        var builder = new JWTClaimsSet.Builder().issuer(ISSUER).audience(ISSUER).subject(userId.toString())
                .issueTime(Date.from(clock.instant())).expirationTime(Date.from(expires))
                .claim("sid", sessionId.toString());
        if (view) {
            builder.claim("support", true);
        }
        var claims = builder.build();
        var token = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        try {
            token.sign(new MACSigner(key));
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
        return token.serialize();
    }

    /** Who a token names, if its signature, kind and dates hold. */
    public Optional<Claims> read(String text) {
        if (text == null || text.isEmpty() || text.length() > 2048) {
            return Optional.empty();
        }
        try {
            var token = SignedJWT.parse(text);
            if (!JWSAlgorithm.HS256.equals(token.getHeader().getAlgorithm()) || !token.verify(new MACVerifier(key))) {
                return Optional.empty();
            }
            var claims = token.getJWTClaimsSet();
            var expires = claims.getExpirationTime();
            if (!ISSUER.equals(claims.getIssuer()) || !claims.getAudience().contains(ISSUER) || expires == null
                    || !clock.instant().isBefore(expires.toInstant())) {
                return Optional.empty();
            }
            return Optional.of(new Claims(new Principal(UUID.fromString(claims.getSubject()),
                    UUID.fromString(claims.getStringClaim("sid"))),
                    Boolean.TRUE.equals(claims.getBooleanClaim("support"))));
        } catch (ParseException | JOSEException | IllegalArgumentException | NullPointerException e) {
            return Optional.empty();
        }
    }
}
