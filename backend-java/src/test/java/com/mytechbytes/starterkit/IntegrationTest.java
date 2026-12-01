package com.mytechbytes.starterkit;

import org.junit.jupiter.api.Assumptions;
import com.mytechbytes.starterkit.common.modules.InstalledModule;
import java.util.List;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.util.UUID;

import com.mytechbytes.starterkit.database.Migrations;
import com.mytechbytes.starterkit.integration.oauth.ProviderAddresses;
import com.mytechbytes.starterkit.notifications.service.Dispatcher;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The whole application on a real port, over a real PostgreSQL and Redis in containers that every such test shares and
 * that end with the test run.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(IntegrationTest.StandIns.class)
public abstract class IntegrationTest {

    /** What stands for outside services. */
    static class StandIns {
        @Bean
        @Primary
        Mailbox mailboxStandIn() {
            return new Mailbox();
        }

        @Bean
        @Primary
        Doorkeeper doorkeeperStandIn() {
            return new Doorkeeper();
        }

        @Bean
        ProviderAddresses providerAddresses() {
            var provider = FakeProvider.shared().address();
            return new ProviderAddresses(provider, provider + "/microsoft", provider + "/apple");
        }
    }

    protected static final String ORIGIN = "https://app.example.test";
    protected static final String EARLIER_KEY = "1f1e1d1c1b1a191817161514131211100f0e0d0c0b0a09080706050403020100";
    protected static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    protected static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8-alpine").withExposedPorts(6379);

    static {
        POSTGRES.start();
        REDIS.start();
        Migrations.migrate(owner());
        // As the environment would give them: the settings are read before the application starts.
        System.setProperty("APP_ENV", "test");
        System.setProperty("APP_ORIGIN", ORIGIN);
        System.setProperty("DATABASE_URL", "postgres://" + POSTGRES.getUsername() + ":" + POSTGRES.getPassword() + "@"
                + POSTGRES.getHost() + ":" + POSTGRES.getFirstMappedPort() + "/" + POSTGRES.getDatabaseName());
        System.setProperty("REDIS_URL", "redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(6379));
        System.setProperty("HTTP_ADDR", "127.0.0.1:0");
        System.setProperty("METRICS_ADDR", "127.0.0.1:0");
        // So that a test can say who is calling, as a proxy in front would.
        System.setProperty("TRUSTED_PROXIES", "127.0.0.1/32");
        System.setProperty("STORAGE_PATH", temporaryFolder());
        // Browsers can be pushed to, including a stand-in on this machine.
        System.setProperty("WEB_PUSH_PRIVATE_KEY", com.mytechbytes.starterkit.integration.push.PushKeys.make());
        System.setProperty("WEB_PUSH_SUBJECT", "mailto:operator@example.com");
        System.setProperty("WEB_PUSH_ALLOW_PRIVATE", "true");
        // Webhooks too. What is refused without it is tested against the guard itself.
        System.setProperty("WEBHOOKS_ALLOW_PRIVATE", "true");
        // Open streams look at their sign-in often, so that a test need not wait.
        System.setProperty("starterkit.stream.heartbeat-ms", "200");
        System.setProperty("AUTH_SECRET", "test-secret-of-at-least-thirty-two-characters");
        System.setProperty("ENCRYPTION_KEY", "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f");
        // A key used before, which still opens what it protected.
        System.setProperty("ENCRYPTION_OTHER_KEYS", EARLIER_KEY);
        System.setProperty("SMTP_HOST", "mail.example.test");
        System.setProperty("SMTP_TLS", "none");
        System.setProperty("MAIL_FROM", "Starter Kit <no-reply@example.com>");
        System.setProperty("SMS_PROVIDER", "mailpit");
        System.setProperty("SMS_DEFAULT_COUNTRY", "IN");
        // Money is taken online, through a stand-in, which also charges saved cards.
        System.setProperty("RAZORPAY_KEY_ID", FakeRazorpay.KEY);
        System.setProperty("RAZORPAY_KEY_SECRET", FakeRazorpay.SECRET);
        System.setProperty("RAZORPAY_WEBHOOK_SECRET", FakeRazorpay.HOOK);
        System.setProperty("RAZORPAY_API_URL", FakeRazorpay.shared().address());
        System.setProperty("RAZORPAY_RECURRING", "true");
        System.setProperty("GOOGLE_CLIENT_ID", "test-client");
        System.setProperty("GOOGLE_CLIENT_SECRET", "test-client-secret");
    }

    private static String temporaryFolder() {
        try {
            return Files.createTempDirectory("starterkit-files").toString();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // None at all in a program built without every module.
    @Autowired(required = false)
    private List<InstalledModule> installed = List.of();

    /** Whether the program is built with a module. */
    protected boolean builtWith(String module) {
        return installed.stream().anyMatch(found -> found.name().equals(module));
    }

    /** Skips a test of a module that the program is built without. */
    protected void needs(String module) {
        Assumptions.assumeTrue(builtWith(module), "built without " + module);
    }

    @Autowired
    protected Mailbox mailbox;

    @Autowired
    protected Dispatcher dispatcher;

    /** Connects as the owner of the tables. */
    protected static PGSimpleDataSource owner() {
        var data = new PGSimpleDataSource();
        data.setUrl(POSTGRES.getJdbcUrl());
        data.setUser(POSTGRES.getUsername());
        data.setPassword(POSTGRES.getPassword());
        return data;
    }

    @LocalServerPort
    protected int port;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected JsonMapper json;

    private final HttpClient client = HttpClient.newHttpClient();

    /** A request to the application; headers are name and value in turn. */
    protected HttpResponse<String> send(String method, String path, String body, String... headers)
            throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).method(method,
                body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (headers.length > 0) {
            request.headers(headers);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    protected HttpResponse<String> get(String path, String... headers) throws IOException, InterruptedException {
        return send("GET", path, null, headers);
    }

    protected JsonNode body(HttpResponse<String> response) {
        return json.readTree(response.body());
    }

    protected String errorCode(HttpResponse<String> response) {
        return body(response).path("error").path("code").asString();
    }

    protected UUID activeUser() {
        var id = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, email, status) VALUES (?, ?, 'active')", id, id + "@example.com");
        return id;
    }
}
