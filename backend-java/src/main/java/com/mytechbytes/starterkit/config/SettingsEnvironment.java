package com.mytechbytes.starterkit.config;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Reads the {@link Settings} before anything else starts, so that a mistake stops the start with every problem named,
 * and tells Spring Boot what follows from them. Listed in META-INF/spring.factories.
 */
public class SettingsEnvironment implements EnvironmentPostProcessor {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        var settings = Settings.load(environment::getProperty);
        // First, so that nothing else, such as a stray variable of Spring's own, overrides what was checked.
        environment.getPropertySources().addFirst(new MapPropertySource("settings", settings.springProperties()));
    }
}
