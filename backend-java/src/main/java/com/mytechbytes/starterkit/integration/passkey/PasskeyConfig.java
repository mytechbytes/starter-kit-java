package com.mytechbytes.starterkit.integration.passkey;

import java.net.URI;

import com.mytechbytes.starterkit.config.Settings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/** Passkeys where the application is reached by a host name, and none where it is reached by a number. */
@Configuration(proxyBeanMethods = false)
class PasskeyConfig {

    @Bean
    PasskeyCeremonies passkeyCeremonies(Settings settings, JsonMapper json) {
        var host = URI.create(settings.appOrigin()).getHost();
        // A host written in numbers, or the bracketed form of an IPv6 address.
        if (host == null || host.startsWith("[") || host.matches("[0-9.]+")) {
            return new NoPasskeys();
        }
        return new WebAuthnCeremonies(host, settings.appOrigin(), json);
    }
}
