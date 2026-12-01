package com.mytechbytes.starterkit;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import tools.jackson.databind.json.JsonMapper;

/** Stands for Google: describes itself, publishes its key and exchanges a code for a signed identity token. */
final class FakeProvider {

    private static FakeProvider shared;

    private final HttpServer server;
    private final RSAKey key;
    private final JsonMapper json = JsonMapper.builder().build();
    /** Claims the next identity token carries, over the usual ones. */
    Map<String, Object> claims = new HashMap<>();
    /** The PKCE challenge and nonce of the visit being answered. */
    String challenge;
    String nonce;
    /** A key the provider does not publish, to forge a token with. */
    boolean forged;

    private FakeProvider() {
        try {
            key = new RSAKeyGenerator(2048).keyID("test").generate();
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/.well-known/openid-configuration", exchange -> answer(exchange, 200, Map.of(
                "issuer", address(), "authorization_endpoint", address() + "/authorize",
                "token_endpoint", address() + "/token", "jwks_uri", address() + "/keys")));
        server.createContext("/keys", exchange -> answer(exchange, 200, new JWKSet(key.toPublicJWK()).toJSONObject()));
        server.createContext("/token", exchange -> {
            var form = new HashMap<String, String>();
            for (var pair : new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8).split("&")) {
                var parts = pair.split("=", 2);
                form.put(parts[0], URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
            }
            if (!"the-code".equals(form.get("code")) || !"test-client-secret".equals(form.get("client_secret"))
                    || !challenge(form.get("code_verifier")).equals(challenge)) {
                answer(exchange, 400, Map.of("error", "invalid_grant"));
                return;
            }
            answer(exchange, 200, Map.of("id_token", token(), "access_token", "unused", "token_type", "Bearer"));
        });
        server.start();
    }

    static synchronized FakeProvider shared() {
        if (shared == null) {
            shared = new FakeProvider();
        }
        return shared;
    }

    String address() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static String challenge(String verifier) {
        try {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private String token() {
        var all = new LinkedHashMap<String, Object>();
        all.put("iss", address());
        all.put("aud", "test-client");
        all.put("exp", Date.from(Instant.now().plusSeconds(300)));
        all.put("nonce", nonce);
        all.putAll(claims);
        try {
            var builder = new JWTClaimsSet.Builder();
            all.forEach(builder::claim);
            var signer = forged ? new RSAKeyGenerator(2048).keyID("test").generate() : key;
            var token = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test").build(), builder.build());
            token.sign(new RSASSASigner(signer));
            return token.serialize();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private void answer(com.sun.net.httpserver.HttpExchange exchange, int status, Object body) throws IOException {
        var bytes = json.writeValueAsBytes(body);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
