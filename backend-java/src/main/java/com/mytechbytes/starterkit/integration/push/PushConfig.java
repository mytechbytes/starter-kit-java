package com.mytechbytes.starterkit.integration.push;

import java.time.Clock;

import com.mytechbytes.starterkit.config.Settings;
import com.mytechbytes.starterkit.integration.outbound.OutboundGuard;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/** Chooses the one {@link PushSender} the settings ask for. */
@Configuration(proxyBeanMethods = false)
class PushConfig {

    @Bean
    PushSender pushSender(Settings settings, JsonMapper json, Clock clock) {
        var push = settings.push();
        return push == null ? new NoPushSender() : new WebPushSender(push.keys(), push.subject(),
                new OutboundGuard(push.allowPrivate()), json, clock);
    }
}
