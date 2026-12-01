package com.mytechbytes.starterkit.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class SettingsTest {

    private static Map<String, String> good() {
        return new HashMap<>(Map.of(
                "APP_ORIGIN", "https://app.example.com/",
                "DATABASE_URL", "postgres://app:p%40ss+word@db:5432/app?sslmode=disable",
                "REDIS_URL", "redis://:secret@cache:6379/0",
                "AUTH_SECRET", "test-secret-of-at-least-thirty-two-characters",
                "ENCRYPTION_KEY", "00".repeat(32),
                "SMTP_HOST", "mail.example.com",
                "MAIL_FROM", "Starter Kit <no-reply@example.com>"));
    }

    private static Settings load(Map<String, String> variables) {
        return Settings.load(variables::get);
    }

    @Test
    void isProductionUnlessSaidOtherwise() {
        var settings = load(good());
        assertThat(settings.production()).isTrue();
        assertThat(settings.appOrigin()).isEqualTo("https://app.example.com");
        assertThat(settings.http()).isEqualTo(new Settings.Listen("", 8080));
        assertThat(settings.metrics()).isNull();
        assertThat(settings.errorService()).isNull();
        assertThat(settings.shutdownTimeout()).isEqualTo(Duration.ofSeconds(15));
    }

    @Test
    void readsTheDatabaseAddress() {
        var database = load(good()).database();
        assertThat(database.jdbcUrl()).isEqualTo("jdbc:postgresql://db:5432/app?sslmode=disable");
        assertThat(database.user()).isEqualTo("app");
        assertThat(database.password()).isEqualTo("p@ss+word");
        assertThat(database.toString()).doesNotContain("word");
    }

    @Test
    void namesEveryProblemAtOnceAndRepeatsNoSecret() {
        var variables = Map.of(
                "APP_ENV", "prod", "APP_ORIGIN", "app.example.com", "DATABASE_URL", "mysql://u:hunter2@db/x",
                "REDIS_URL", "redis hunter2", "HTTP_ADDR", "8080", "LOG_LEVEL", "loud", "TRUSTED_PROXIES", "10.0.0.1",
                "SHUTDOWN_TIMEOUT", "0s", "ERROR_REPORTING_DSN", "hunter2", "TRACE_SAMPLE_RATIO", "2");
        assertThatThrownBy(() -> load(variables)).isInstanceOfSatisfying(Settings.Invalid.class, refusal -> {
            for (var name : List.of("APP_ENV", "APP_ORIGIN", "DATABASE_URL", "REDIS_URL", "HTTP_ADDR", "LOG_LEVEL",
                    "TRUSTED_PROXIES", "SHUTDOWN_TIMEOUT", "ERROR_REPORTING_DSN", "TRACE_SAMPLE_RATIO")) {
                assertThat(refusal.problems()).as(name).anyMatch(problem -> problem.startsWith(name + " "));
            }
            assertThat(refusal.getMessage()).doesNotContain("hunter2");
        });
        assertThatThrownBy(() -> load(Map.of())).hasMessageContaining("APP_ORIGIN is required")
                .hasMessageContaining("DATABASE_URL is required").hasMessageContaining("REDIS_URL is required");
    }

    @Test
    void refusesWhatIsUnsafeInProduction() {
        var variables = good();
        variables.put("APP_ORIGIN", "http://app.example.com");
        variables.put("ERROR_REPORTING_DSN", "http://key@errors.example.com/1");
        assertThatThrownBy(() -> load(variables)).hasMessageContaining("APP_ORIGIN must use https in production")
                .hasMessageContaining("ERROR_REPORTING_DSN must use https in production");
        variables.put("APP_ENV", "development");
        assertThat(load(variables).production()).isFalse();
    }

    @Test
    void keepsFilesInAFolderOrABucket() {
        assertThat(load(good()).storage()).isEqualTo(new Settings.Storage("./data/uploads", null));
        var variables = good();
        variables.put("STORAGE_DRIVER", "s3");
        assertThatThrownBy(() -> load(variables)).hasMessageContaining("S3_REGION is required")
                .hasMessageContaining("S3_BUCKET is required").hasMessageContaining("S3_SECRET_ACCESS_KEY is required");
        variables.putAll(Map.of("S3_REGION", "eu-west-1", "S3_BUCKET", "files", "S3_ACCESS_KEY_ID", "id",
                "S3_SECRET_ACCESS_KEY", "hunter2"));
        var bucket = load(variables).storage().s3();
        assertThat(bucket.endpoint()).hasToString("https://s3.eu-west-1.amazonaws.com");
        assertThat(bucket.toString()).doesNotContain("hunter2");
        variables.putAll(Map.of("S3_ENDPOINT", "http://storage.local", "S3_PREFIX", "../x", "S3_PATH_STYLE", "yes"));
        assertThatThrownBy(() -> load(variables)).hasMessageContaining("S3_ENDPOINT must")
                .hasMessageContaining("S3_PREFIX must").hasMessageContaining("S3_PATH_STYLE must");
    }

    @Test
    void takesNoTestKeysForTheHumanCheckInProduction() {
        assertThat(load(good()).turnstile()).isNull();
        var variables = good();
        variables.put("TURNSTILE_SITE_KEY", "1x00000000000000000000AA");
        assertThatThrownBy(() -> load(variables)).hasMessageContaining("TURNSTILE_SECRET_KEY is required");
        variables.put("TURNSTILE_SECRET_KEY", "1x0000000000000000000000000000000AA");
        assertThatThrownBy(() -> load(variables)).hasMessageContaining("test keys");
        variables.put("APP_ENV", "development");
        assertThat(load(variables).turnstile().siteKey()).startsWith("1x");
        variables.putAll(Map.of("APP_ENV", "production", "TURNSTILE_SITE_KEY", "real", "TURNSTILE_SECRET_KEY",
                "real", "TURNSTILE_VERIFY_URL", "https://elsewhere.example.com"));
        assertThatThrownBy(() -> load(variables)).hasMessageContaining("TURNSTILE_VERIFY_URL must be left out");
    }

    @Test
    void takesOnlinePaymentsOnlyWithAllThreeKeysAndRazorpaysOwnAddressInProduction() {
        assertThat(load(good()).razorpay()).isNull();
        var variables = good();
        variables.put("RAZORPAY_KEY_ID", "rzp_live_x");
        assertThatThrownBy(() -> load(variables)).hasMessageContaining("RAZORPAY_KEY_SECRET is required")
                .hasMessageContaining("RAZORPAY_WEBHOOK_SECRET is required");
        variables.putAll(Map.of("RAZORPAY_KEY_SECRET", "key-hunter2", "RAZORPAY_WEBHOOK_SECRET", "hook-hunter2"));
        var account = load(variables).razorpay();
        assertThat(account.apiUrl()).isEqualTo("https://api.razorpay.com");
        assertThat(account.recurring()).isFalse();
        assertThat(account.toString()).doesNotContain("hunter2").doesNotContain("rzp_live_x");
        variables.put("RAZORPAY_API_URL", "https://elsewhere.example.com");
        assertThatThrownBy(() -> load(variables)).hasMessageContaining("RAZORPAY_API_URL must be left out");
        variables.putAll(Map.of("APP_ENV", "development", "RAZORPAY_RECURRING", "yes"));
        assertThatThrownBy(() -> load(variables)).hasMessageContaining("RAZORPAY_RECURRING must be true or false");
    }

    @Test
    void letsWebhooksReachThePrivateNetworkOnlyOutsideProduction() {
        var variables = good();
        assertThat(load(variables).webhooksAllowPrivate()).isFalse();
        variables.put("WEBHOOKS_ALLOW_PRIVATE", "true");
        assertThatThrownBy(() -> load(variables)).hasMessageContaining("WEBHOOKS_ALLOW_PRIVATE must not be true");
        variables.put("APP_ENV", "development");
        assertThat(load(variables).webhooksAllowPrivate()).isTrue();
        variables.put("WEBHOOKS_ALLOW_PRIVATE", "yes");
        assertThatThrownBy(() -> load(variables)).hasMessageContaining("WEBHOOKS_ALLOW_PRIVATE must be true or false");
    }

    @Test
    void keepsMetricsApartFromRequests() {
        var variables = good();
        variables.put("HTTP_ADDR", ":8080");
        variables.put("METRICS_ADDR", ":8080");
        assertThatThrownBy(() -> load(variables)).hasMessageContaining("METRICS_ADDR must not be the address");
        variables.put("METRICS_ADDR", ":9090");
        assertThat(load(variables).springProperties()).containsEntry("management.server.port", 9090);
        variables.remove("METRICS_ADDR");
        assertThat(load(variables).springProperties()).containsEntry("management.server.port", -1);
    }

    @Test
    void holdsSignInSettingsToTheirForm() {
        var variables = good();
        variables.put("AUTH_SECRET", "hunter2");
        variables.put("ENCRYPTION_KEY", "hunter2");
        variables.put("ENCRYPTION_OTHER_KEYS", "hunter2");
        variables.put("SMTP_TLS", "none");
        variables.put("SMS_PROVIDER", "mailpit");
        variables.put("GOOGLE_CLIENT_ID", "only-half");
        variables.put("APPLE_CLIENT_ID", "app");
        variables.put("MICROSOFT_CLIENT_ID", "m");
        variables.put("MICROSOFT_CLIENT_SECRET", "s");
        variables.put("MICROSOFT_TENANT", "../elsewhere");
        assertThatThrownBy(() -> load(variables)).isInstanceOfSatisfying(Settings.Invalid.class, refusal -> {
            for (var name : List.of("AUTH_SECRET", "ENCRYPTION_KEY", "ENCRYPTION_OTHER_KEYS", "SMTP_TLS", "SMS_PROVIDER",
                    "GOOGLE_CLIENT_SECRET", "APPLE_PRIVATE_KEY", "APPLE_TEAM_ID", "MICROSOFT_TENANT")) {
                assertThat(refusal.problems()).as(name).anyMatch(problem -> problem.startsWith(name + " "));
            }
            assertThat(refusal.getMessage()).doesNotContain("hunter2");
        });
        var settings = load(good());
        assertThat(settings.secrets().toString() + settings.mail() + settings.sms()).doesNotContain("secret-of");
    }

    @Test
    void understandsAnErrorServiceAndACollector() {
        var variables = good();
        variables.put("ERROR_REPORTING_DSN", "https://abc@errors.example.com/base/7");
        variables.put("OTEL_EXPORTER_OTLP_ENDPOINT", "http://collector:4318/");
        var settings = load(variables);
        assertThat(settings.errorService().endpoint()).hasToString("https://errors.example.com/base/api/7/envelope/");
        assertThat(settings.errorService().key()).isEqualTo("abc");
        assertThat(settings.errorService().toString()).doesNotContain("abc");
        assertThat(settings.springProperties())
                .containsEntry("management.opentelemetry.tracing.export.otlp.endpoint", "http://collector:4318/v1/traces");
    }
}
