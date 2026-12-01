package com.mytechbytes.starterkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The program as it is run: each command in a process of its own, told its settings by the environment, with a database
 * of its own.
 */
class CommandsTest extends IntegrationTest {

    /** A mail server that accepts every message and keeps it. */
    private static final class MailServer implements AutoCloseable {
        private final ServerSocket socket;
        final BlockingQueue<String> messages = new LinkedBlockingQueue<>();

        MailServer() throws IOException {
            socket = new ServerSocket(0, 10, InetAddress.getLoopbackAddress());
            Thread.ofVirtual().start(() -> {
                while (!socket.isClosed()) {
                    try (var connection = socket.accept()) {
                        talk(connection);
                    } catch (IOException e) {
                        // The test is over, or the caller went away.
                    }
                }
            });
        }

        private void talk(Socket connection) throws IOException {
            var in = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8));
            var out = new PrintStream(connection.getOutputStream(), true, StandardCharsets.UTF_8);
            out.print("220 ready\r\n");
            String line;
            while ((line = in.readLine()) != null) {
                if (line.startsWith("DATA")) {
                    out.print("354 go on\r\n");
                    var message = new StringBuilder();
                    while ((line = in.readLine()) != null && !line.equals(".")) {
                        message.append(line).append('\n');
                    }
                    messages.add(message.toString());
                    out.print("250 kept\r\n");
                } else if (line.startsWith("QUIT")) {
                    out.print("221 goodbye\r\n");
                    return;
                } else {
                    out.print("250 yes\r\n");
                }
            }
        }

        int port() {
            return socket.getLocalPort();
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }

    @TempDir
    Path logs;

    private final List<Process> running = new ArrayList<>();

    private Process start(String command, Map<String, String> environment) throws IOException {
        var java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        var builder = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"),
                StarterKitApplication.class.getName(), command)
                .redirectErrorStream(true)
                .redirectOutput(logs.resolve(command + ".log").toFile());
        // Only what the test says, whatever this machine's environment holds.
        builder.environment().keySet().removeIf(name -> !name.equals("PATH") && !name.equals("HOME"));
        builder.environment().putAll(environment);
        var process = builder.start();
        running.add(process);
        return process;
    }

    private String output(String command) {
        try {
            return Files.readString(logs.resolve(command + ".log"));
        } catch (IOException e) {
            return "";
        }
    }

    private String finished(String command, Map<String, String> environment, int status)
            throws IOException, InterruptedException {
        var process = start(command, environment);
        assertThat(process.waitFor(90, TimeUnit.SECONDS)).as(command + " ends\n" + output(command)).isTrue();
        assertThat(process.exitValue()).as(output(command)).isEqualTo(status);
        return output(command);
    }

    private static void within(Duration time, BooleanSupplier what, java.util.function.Supplier<String> otherwise)
            throws InterruptedException {
        var end = System.nanoTime() + time.toNanos();
        while (!what.getAsBoolean()) {
            assertThat(System.nanoTime()).as(otherwise).isLessThan(end);
            Thread.sleep(200);
        }
    }

    private static int freePort() throws IOException {
        try (var socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        }
    }

    @Test
    void migrateSeedServeAndWorkerRunAsPrograms() throws Exception {
        jdbc.execute("CREATE DATABASE commands");
        try (var mail = new MailServer(); var client = HttpClient.newHttpClient()) {
            var port = freePort();
            var environment = new HashMap<String, String>();
            for (var name : List.of("APP_ENV", "APP_ORIGIN", "AUTH_SECRET", "ENCRYPTION_KEY", "MAIL_FROM")) {
                environment.put(name, System.getProperty(name));
            }
            environment.put("DATABASE_URL", "postgres://" + POSTGRES.getUsername() + ":" + POSTGRES.getPassword() + "@"
                    + POSTGRES.getHost() + ":" + POSTGRES.getFirstMappedPort() + "/commands");
            // A numbered store of its own, so that the limits counted here are not the other tests'.
            environment.put("REDIS_URL", "redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(6379) + "/1");
            environment.put("HTTP_ADDR", "127.0.0.1:" + port);
            environment.put("STORAGE_PATH", logs.resolve("uploads").toString());
            environment.put("SMTP_HOST", "127.0.0.1");
            environment.put("SMTP_PORT", String.valueOf(mail.port()));
            environment.put("SMTP_TLS", "none");

            var migrated = finished("migrate", environment, 0);
            assertThat(migrated).contains("database is at migration 19");
            if (builtWith("billing")) {
                assertThat(migrated).contains("billing is at migration 2");
            }

            assertThat(finished("seed", environment, 1)).contains("SEED_PASSWORD");
            environment.put("SEED_PASSWORD", "a sample password");
            assertThat(finished("seed", environment, 0)).contains("made owner@example.com");
            assertThat(finished("seed", environment, 0)).contains("exist already");

            var server = start("serve", environment);
            var base = "http://127.0.0.1:" + port;
            within(Duration.ofSeconds(90), () -> {
                try {
                    return client.send(HttpRequest.newBuilder(URI.create(base + "/readyz")).build(),
                            HttpResponse.BodyHandlers.discarding()).statusCode() == 200;
                } catch (IOException e) {
                    return false;
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }, () -> "the server is ready\n" + output("serve"));
            assertThat(server.isAlive()).isTrue();
            finished("healthcheck", environment, 0);

            var asked = client.send(HttpRequest.newBuilder(URI.create(base + "/api/v1/auth/password/forgot"))
                    .header("Content-Type", "application/json")
                    .header("Origin", System.getProperty("APP_ORIGIN"))
                    .header("X-Requested-With", "test")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"email\":\"member@example.com\"}"))
                    .build(), HttpResponse.BodyHandlers.ofString());
            assertThat(asked.statusCode()).as(asked.body()).isEqualTo(204);
            // The server only queues it.
            assertThat(mail.messages.poll(2, TimeUnit.SECONDS)).isNull();

            var worker = start("worker", environment);
            var message = mail.messages.poll(90, TimeUnit.SECONDS);
            assertThat(message).as(output("worker")).contains("member@example.com");
            assertThat(worker.isAlive()).as(output("worker")).isTrue();
        } finally {
            for (var process : running) {
                process.destroy();
                if (!process.waitFor(20, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                }
            }
        }
    }
}
