package com.mytechbytes.starterkit.integration.report;

import java.time.Clock;

import com.mytechbytes.starterkit.config.Settings;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/** Chooses the one {@link ErrorReporter} the settings ask for. */
@Configuration(proxyBeanMethods = false)
class ReportConfig {

    @Bean
    ErrorReporter errorReporter(Settings settings, JsonMapper json, Clock clock, MeterRegistry meters) {
        if (settings.errorService() == null) {
            return new LogOnlyReporter();
        }
        return new SentryReporter(settings, json, clock,
                outcome -> meters.counter("starterkit.error.reports", "outcome", outcome).increment());
    }
}
