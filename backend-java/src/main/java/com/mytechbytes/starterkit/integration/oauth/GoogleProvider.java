package com.mytechbytes.starterkit.integration.oauth;

import java.util.Map;

import com.mytechbytes.starterkit.config.Settings;
import org.springframework.security.oauth2.jwt.Jwt;
import tools.jackson.databind.json.JsonMapper;

public class GoogleProvider extends OidcProvider {

    private final Settings.OAuthClient client;

    public GoogleProvider(Settings.OAuthClient client, String address, JsonMapper json) {
        super(address, client.clientId(), json);
        this.client = client;
    }

    @Override
    public String key() {
        return "google";
    }

    @Override
    String clientSecret() {
        return client.clientSecret();
    }

    @Override
    String scope() {
        return "openid email profile";
    }

    @Override
    Map<String, String> extra() {
        return Map.of("prompt", "select_account");
    }

    @Override
    boolean emailVerified(Jwt token) {
        return isTrue(token.getClaim("email_verified"));
    }
}
