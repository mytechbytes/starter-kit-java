package com.mytechbytes.starterkit.integration.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

import com.mytechbytes.starterkit.config.Settings;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileStoreTest {

    @TempDir
    Path folder;

    @Test
    void keepsFilesInAFolderAndNothingOutsideIt() throws IOException {
        var store = new LocalFileStore(folder.resolve("uploads"));
        store.check();
        store.put("avatar/a-1.jpg", new byte[] {1, 2, 3});
        assertThat(store.read("avatar/a-1.jpg")).hasValue(new byte[] {1, 2, 3});
        store.delete("avatar/a-1.jpg");
        store.delete("avatar/a-1.jpg");
        assertThat(store.read("avatar/a-1.jpg")).isEmpty();
        for (var key : new String[] {"../secret.txt", "avatar/../../a.jpg", "/etc/passwd", "avatar/A.jpg", "a.jpg"}) {
            assertThatThrownBy(() -> store.read(key)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    private static Settings.S3 bucket(String endpoint, boolean pathStyle, String prefix) {
        // The keys the signature's description publishes for its worked examples.
        return new Settings.S3(URI.create(endpoint), "us-east-1", "examplebucket", "AKIAIOSFODNN7EXAMPLE",
                "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY", pathStyle, prefix);
    }

    @Test
    void signsAsTheStandardShows() {
        var store = new S3FileStore(bucket("https://s3.amazonaws.com", false, ""), Clock.systemUTC());
        var at = Instant.parse("2013-05-24T00:00:00Z");
        var reading = store.signed("GET", store.address("test.txt"), Map.of("Range", "bytes=0-9"), new byte[0], at);
        assertThat(reading.get("Authorization"))
                .endsWith("Signature=f0e8bdb87c964420e857bd35b5d6ed310bd44f0170aba48dd91039c6036bdb41");
        var writing = store.signed("PUT", store.address("test$file.text"),
                Map.of("Date", "Fri, 24 May 2013 00:00:00 GMT", "X-Amz-Storage-Class", "REDUCED_REDUNDANCY"),
                "Welcome to Amazon S3.".getBytes(StandardCharsets.UTF_8), at);
        assertThat(writing.get("Authorization"))
                .endsWith("Signature=98ad721746da40c64f1a55b78f14c238d841ea1380cd77a1b5971af0ece108bd");
    }

    @Test
    void namesTheBucketInTheHostOrThePath() {
        var virtual = new S3FileStore(bucket("https://storage.example.com", false, ""), Clock.systemUTC());
        assertThat(virtual.address("avatar/a.jpg"))
                .hasToString("https://examplebucket.storage.example.com/avatar/a.jpg");
        var path = new S3FileStore(bucket("https://storage.example.com:443", true, "live/"), Clock.systemUTC());
        assertThat(path.address("avatar/a.jpg"))
                .hasToString("https://storage.example.com/examplebucket/live/avatar/a.jpg");
        assertThat(path.address("")).hasToString("https://storage.example.com/examplebucket");
    }

    @Test
    void asksAServiceAndTriesAgainOnlyWhereItMayHelp() throws IOException {
        var asked = new ArrayList<String>();
        var answers = new LinkedList<>(List.of("200 ", "503 SlowDown", "200 body", "404 NoSuchKey", "404 NoSuchBucket",
                "403 AccessDenied", "500 x", "500 x", "500 x"));
        var service = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        service.createContext("/", exchange -> {
            asked.add(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " "
                    + exchange.getRequestHeaders().getFirst("Authorization").startsWith("AWS4-HMAC-SHA256 "));
            exchange.getRequestBody().readAllBytes();
            var next = answers.removeFirst().split(" ", 2);
            var status = Integer.parseInt(next[0]);
            var body = (status < 300 ? next[1] : "<Error><Code>" + next[1] + "</Code></Error>")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        service.start();
        try {
            var store = new S3FileStore(bucket("http://127.0.0.1:" + service.getAddress().getPort(), true, ""),
                    Clock.systemUTC(), Duration.ofMillis(1));
            store.put("avatar/a.jpg", new byte[] {1});
            assertThat(store.read("avatar/a.jpg")).hasValue("body".getBytes(StandardCharsets.UTF_8));
            assertThat(store.read("avatar/a.jpg")).isEmpty();
            // A bucket that is not there is a fault, not an absent file.
            assertThatThrownBy(() -> store.read("avatar/a.jpg")).hasMessageContaining("NoSuchBucket");
            assertThatThrownBy(() -> store.delete("avatar/a.jpg")).hasMessageContaining("AccessDenied");
            assertThatThrownBy(() -> store.put("avatar/a.jpg", new byte[0])).hasMessageContaining("500");
            assertThat(answers).isEmpty();
            assertThat(asked).hasSize(9).allMatch(line -> line.endsWith(" true"))
                    .first().isEqualTo("PUT /examplebucket/avatar/a.jpg true");
        } finally {
            service.stop(0);
        }
    }

    @Test
    void saysHowLargeAFileIs() throws IOException {
        var local = new LocalFileStore(folder);
        assertThat(local.size("avatar/b.jpg")).isEmpty();
        local.put("avatar/b.jpg", new byte[] {1, 2, 3});
        assertThat(local.size("avatar/b.jpg")).hasValue(3);
        var service = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        service.createContext("/", exchange -> {
            var there = exchange.getRequestURI().getPath().endsWith("b.jpg");
            if (there) {
                exchange.getResponseHeaders().set("Content-Length", "3");
            }
            exchange.sendResponseHeaders(there ? 200 : 404, -1);
            exchange.close();
        });
        service.start();
        try {
            var remote = new S3FileStore(bucket("http://127.0.0.1:" + service.getAddress().getPort(), true, ""),
                    Clock.systemUTC(), Duration.ofMillis(1));
            assertThat(remote.size("avatar/b.jpg")).hasValue(3);
            assertThat(remote.size("avatar/c.jpg")).isEmpty();
        } finally {
            service.stop(0);
        }
    }
}
