package com.mytechbytes.starterkit.integration.oauth;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the three providers share: the provider describes itself, the browser is sent with a state, a nonce and a PKCE
 * challenge, and the identity token that comes back is checked for signature, issuer, audience, dates and nonce.
 */
public abstract class OidcProvider implements IdentityProvider {

    /** What the provider says about itself. */
    private record Description(String authorizationEndpoint, String tokenEndpoint, NimbusJwtDecoder keys) {
    }

    private final String discovery;
    private final String clientId;
    private final JsonMapper json;
    // A redirect would carry the secret elsewhere.
    private final HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(15)).build();
    private volatile Description described;

    OidcProvider(String discovery, String clientId, JsonMapper json) {
        this.discovery = discovery;
        this.clientId = clientId;
        this.json = json;
    }

    /** The issuer the provider's description must name. */
    String describedIssuer() {
        return discovery;
    }

    /** Refuses a token whose issuer is not the right one. */
    void checkIssuer(Jwt token) {
        if (!describedIssuer().equals(token.getClaimAsString("iss"))) {
            throw new Refused("the token's issuer is not the provider's");
        }
    }

    abstract String clientSecret();

    abstract String scope();

    Map<String, String> extra() {
        return Map.of();
    }

    abstract boolean emailVerified(Jwt token);

    /** Read the first time it is needed, so that the server starts without reaching anyone. A failure is tried again. */
    private Description describe() {
        var found = described;
        if (found != null) {
            return found;
        }
        var document = fetch(HttpRequest.newBuilder(URI.create(discovery + "/.well-known/openid-configuration")));
        if (!describedIssuer().equals(document.path("issuer").asString(""))) {
            throw new Refused("the provider describes another issuer");
        }
        var keys = NimbusJwtDecoder.withJwkSetUri(document.path("jwks_uri").asString())
                .jwsAlgorithm(SignatureAlgorithm.RS256).jwsAlgorithm(SignatureAlgorithm.ES256).build();
        // The issuer and audience are checked here, as one provider has an issuer for each tenant.
        keys.setJwtValidator(new DelegatingOAuth2TokenValidator<>(new JwtTimestampValidator(Duration.ofMinutes(1))));
        found = new Description(document.path("authorization_endpoint").asString(),
                document.path("token_endpoint").asString(), keys);
        described = found;
        return found;
    }

    private JsonNode fetch(HttpRequest.Builder request) {
        try {
            var response = client.send(request.timeout(Duration.ofSeconds(15)).build(),
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200 || response.body().length() > 1 << 20) {
                throw new Refused(key() + " answered " + response.statusCode());
            }
            return json.readTree(response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Refused("interrupted while asking " + key());
        } catch (java.io.IOException | tools.jackson.core.JacksonException e) {
            throw new Refused("could not reach " + key() + ": " + e.getClass().getSimpleName());
        }
    }

    private static String form(Map<String, String> values) {
        return values.entrySet().stream()
                .map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    private static String challenge(String verifier) {
        try {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public URI authorizationUrl(Departure departure) {
        var query = new LinkedHashMap<String, String>();
        query.put("client_id", clientId);
        query.put("redirect_uri", departure.redirect());
        query.put("response_type", "code");
        query.put("scope", scope());
        query.put("state", departure.state());
        query.put("nonce", departure.nonce());
        query.put("code_challenge", challenge(departure.verifier()));
        query.put("code_challenge_method", "S256");
        query.putAll(extra());
        var endpoint = describe().authorizationEndpoint();
        return URI.create(endpoint + (endpoint.contains("?") ? "&" : "?") + form(query));
    }

    private static String claim(Jwt token, String name) {
        var value = token.getClaim(name);
        return value instanceof String text ? text : "";
    }

    /** Providers write booleans as booleans or as words. */
    static boolean isTrue(Object value) {
        return Boolean.TRUE.equals(value) || "true".equals(value) || "1".equals(value);
    }

    @Override
    public ExternalIdentity exchange(Answer answer) {
        var description = describe();
        var values = new LinkedHashMap<String, String>();
        values.put("grant_type", "authorization_code");
        values.put("code", answer.code());
        values.put("redirect_uri", answer.redirect());
        values.put("code_verifier", answer.verifier());
        values.put("client_id", clientId);
        values.put("client_secret", clientSecret());
        var response = fetch(HttpRequest.newBuilder(URI.create(description.tokenEndpoint()))
                .header("Content-Type", "application/x-www-form-urlencoded").header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(form(values))));
        Jwt token;
        try {
            token = description.keys().decode(response.path("id_token").asString(""));
        } catch (JwtException | IllegalArgumentException e) {
            throw new Refused("the identity token cannot be believed");
        }
        checkIssuer(token);
        if (token.getAudience() == null || !token.getAudience().contains(clientId)) {
            throw new Refused("the identity token is for another application");
        }
        if (token.getExpiresAt() == null) {
            throw new Refused("the identity token does not end");
        }
        if (!answer.nonce().equals(token.getClaim("nonce"))) {
            throw new Refused("the identity token answers another visit");
        }
        var subject = token.getSubject();
        if (subject == null || subject.isEmpty()) {
            throw new Refused("the identity token names nobody");
        }
        var first = claim(token, "given_name");
        var last = claim(token, "family_name");
        if (first.isEmpty() && last.isEmpty()) {
            first = claim(token, "name");
        }
        var email = claim(token, "email");
        return new ExternalIdentity(key(), token.getClaimAsString("iss"), subject, email,
                !email.isEmpty() && emailVerified(token), first, last);
    }
}
