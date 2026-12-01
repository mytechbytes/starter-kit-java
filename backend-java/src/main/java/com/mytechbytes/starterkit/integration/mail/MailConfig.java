package com.mytechbytes.starterkit.integration.mail;

import java.time.Clock;

import com.mytechbytes.starterkit.config.Settings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class MailConfig {

    @Bean
    MailTransport mailTransport(Settings settings, Clock clock) {
        return new SmtpMailTransport(settings.mail(), clock);
    }
}
