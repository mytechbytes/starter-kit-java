package com.mytechbytes.starterkit.integration.oauth;

import java.time.Clock;
import java.util.ArrayList;

import com.mytechbytes.starterkit.config.Settings;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/** Makes a strategy for each provider that has credentials. */
@Configuration(proxyBeanMethods = false)
class OauthConfig {

    @Bean
    IdentityProviders identityProviders(Settings settings, JsonMapper json, Clock clock,
            ObjectProvider<ProviderAddresses> addresses) {
        var at = addresses.getIfAvailable(() -> ProviderAddresses.REAL);
        var providers = new ArrayList<IdentityProvider>();
        var configured = settings.providers();
        if (configured.google() != null) {
            providers.add(new GoogleProvider(configured.google(), at.google(), json));
        }
        if (configured.microsoft() != null) {
            providers.add(new MicrosoftProvider(configured.microsoft(), at.microsoft(), json));
        }
        if (configured.apple() != null) {
            providers.add(new AppleProvider(configured.apple(), at.apple(), json, clock));
        }
        return new IdentityProviders(providers);
    }
}
