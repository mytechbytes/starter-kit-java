package com.mytechbytes.starterkit.integration.captcha;

import com.mytechbytes.starterkit.config.Settings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/** Chooses the one {@link HumanCheck} the settings ask for. */
@Configuration(proxyBeanMethods = false)
class CaptchaConfig {

    @Bean
    HumanCheck humanCheck(Settings settings, JsonMapper json) {
        return settings.turnstile() == null ? new NoHumanCheck() : new TurnstileCheck(settings.turnstile(), json);
    }
}
