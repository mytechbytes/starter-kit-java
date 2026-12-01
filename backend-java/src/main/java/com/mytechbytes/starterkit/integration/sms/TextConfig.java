package com.mytechbytes.starterkit.integration.sms;

import com.mytechbytes.starterkit.config.Settings;
import com.mytechbytes.starterkit.integration.mail.MailTransport;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/** Chooses the one {@link TextTransport} the settings ask for. */
@Configuration(proxyBeanMethods = false)
class TextConfig {

    @Bean
    TextTransport textTransport(Settings settings, MailTransport mail, JsonMapper json) {
        return switch (settings.sms().provider()) {
            case "mailpit" -> new MailboxTextTransport(mail);
            case "twilio" -> new TwilioTextTransport(settings.sms());
            case "webhook" -> new WebhookTextTransport(settings.sms(), json);
            default -> new NoTextTransport();
        };
    }
}
