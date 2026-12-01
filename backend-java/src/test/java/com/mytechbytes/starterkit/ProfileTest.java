package com.mytechbytes.starterkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** One's own profile, its picture and the copy of one's data. */
class ProfileTest extends IntegrationTest {

    @AfterEach
    void noFieldsOfOurOwn() {
        jdbc.update("UPDATE system_settings SET value = '[]' WHERE key = 'profile_fields'");
    }

    private JsonNode ok(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return body(response);
    }

    private String form(Object... changes) {
        var values = new LinkedHashMap<String, Object>(Map.of("firstName", "Mira", "lastName", "Das", "name",
                "Mira Das", "jobTitle", "", "company", "", "timezone", "Asia/Kolkata", "language", "en", "country",
                "in", "address", "", "city", ""));
        values.put("postcode", "");
        values.put("dateOfBirth", "");
        values.put("customFields", Map.of());
        for (var i = 0; i < changes.length; i += 2) {
            values.put((String) changes[i], changes[i + 1]);
        }
        return json.writeValueAsString(values);
    }

    private static HttpResponse<String> change(Browser browser, String body) {
        return browser.send("PATCH", "/api/v1/profile", body);
    }

    @Test
    void showsAndSavesTheProfile() {
        var person = Person.join(this, "Mira");
        var browser = person.browser();
        var before = ok(browser.get("/profile"));
        assertThat(before.path("user").path("email").asString()).isEqualTo(person.email());
        assertThat(before.path("completion").path("missing").toString()).contains("Picture", "Company");

        var saved = ok(change(browser, form("company", "Orbit", "city", " Pune ", "dateOfBirth", "1990-04-12")));
        assertThat(saved.path("company").asString()).isEqualTo("Orbit");
        assertThat(saved.path("city").asString()).isEqualTo("Pune");
        assertThat(saved.path("country").asString()).isEqualTo("IN");
        assertThat(saved.path("dateOfBirth").asString()).isEqualTo("1990-04-12");
        assertThat(saved.path("completion").path("percent").asInt())
                .isGreaterThan(before.path("completion").path("percent").asInt());

        var wrong = change(browser, form("name", " ", "timezone", "Local", "language", "xx", "country", "India",
                "dateOfBirth", "2999-01-01", "jobTitle", "x".repeat(81)));
        assertThat(wrong.statusCode()).isEqualTo(422);
        var fields = body(wrong).path("error").path("fields");
        for (var name : new String[] {"name", "timezone", "language", "country", "dateOfBirth", "jobTitle"}) {
            assertThat(fields.has(name)).as(name + " in " + wrong.body()).isTrue();
        }
        // What the form does not hold cannot be changed through it.
        assertThat(change(browser, form("email", "someone@example.com")).statusCode()).isEqualTo(400);

        assertThat(browser.send("PUT", "/api/v1/profile/language", "{\"language\":\"hi\"}").statusCode())
                .isEqualTo(204);
        var hindi = browser.send("PUT", "/api/v1/profile/language", "{\"language\":\"fr\"}", "Accept-Language", "hi");
        assertThat(hindi.statusCode()).isEqualTo(422);
        assertThat(hindi.body()).contains("भाषा");
        assertThat(ok(browser.get("/profile/activity")).path("items").toString()).contains("updated this profile");
    }

    @Test
    void asksForTheFieldsOfTheInstallation() {
        jdbc.update("UPDATE system_settings SET value = ?::jsonb WHERE key = 'profile_fields'", """
                [{"key":"employee","label":"Employee number","type":"number","required":true},
                 {"key":"shirt","label":"Shirt size","type":"select","options":["S","M"],"required":false},
                 {"key":"joined","label":"Joined on","type":"date","required":false}]""");
        var browser = Person.join(this, "Ira").browser();
        var shown = ok(browser.get("/profile"));
        assertThat(shown.path("fields").size()).isEqualTo(3);
        assertThat(shown.path("completion").path("missing").toString()).contains("Employee number");

        var wrong = change(browser, form("customFields", Map.of("shirt", "XL", "joined", "soon", "unknown", "x")));
        assertThat(wrong.statusCode()).isEqualTo(422);
        var fields = body(wrong).path("error").path("fields");
        for (var key : new String[] {"employee", "shirt", "joined", "unknown"}) {
            assertThat(fields.has("customFields." + key)).as(key).isTrue();
        }
        var saved = ok(change(browser, form("customFields", Map.of("employee", "42", "shirt", "M"))));
        assertThat(saved.path("customFields").path("shirt").asString()).isEqualTo("M");
    }

    private static byte[] png(int width, int height) {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        var graphics = image.createGraphics();
        graphics.setColor(Color.RED);
        graphics.fillRect(0, 0, width / 2, height);
        graphics.dispose();
        var out = new ByteArrayOutputStream();
        try {
            ImageIO.write(image, "png", out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    private HttpResponse<byte[]> raw(Browser browser, HttpRequest.Builder request) throws Exception {
        request.header("Cookie", browser.cookies.entrySet().stream().map(c -> c.getKey() + "=" + c.getValue())
                .collect(Collectors.joining("; ")));
        try (var client = HttpClient.newHttpClient()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        }
    }

    private HttpResponse<byte[]> upload(Browser browser, String field, byte[] data) throws Exception {
        var edge = "----starterkit";
        var out = new ByteArrayOutputStream();
        out.write(("--" + edge + "\r\nContent-Disposition: form-data; name=\"" + field
                + "\"; filename=\"me.png\"\r\nContent-Type: image/png\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(data);
        out.write(("\r\n--" + edge + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return raw(browser, HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/profile/avatar"))
                .header("Content-Type", "multipart/form-data; boundary=" + edge).header("Origin", ORIGIN)
                .header("X-Requested-With", "test")
                .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray())));
    }

    private HttpResponse<byte[]> fetch(Browser browser, String path) throws Exception {
        return raw(browser, HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)));
    }

    private static String text(HttpResponse<byte[]> response) {
        return new String(response.body(), StandardCharsets.UTF_8);
    }

    @Test
    void keepsASquarePictureForThoseWhoMaySeeIt() throws Exception {
        var person = Person.join(this, "Pat");
        var browser = person.browser();
        var uploaded = upload(browser, "picture", png(600, 300));
        assertThat(uploaded.statusCode()).as(text(uploaded)).isEqualTo(200);
        var address = json.readTree(uploaded.body()).path("user").path("avatarUrl").asString();
        assertThat(address).startsWith("/api/v1/files/");

        var served = fetch(browser, address);
        assertThat(served.statusCode()).isEqualTo(200);
        assertThat(served.headers().firstValue("Content-Type")).hasValue("image/jpeg");
        assertThat(served.headers().allValues("Cache-Control")).containsExactly("private, max-age=86400, immutable");
        var picture = ImageIO.read(new ByteArrayInputStream(served.body()));
        assertThat(picture.getWidth()).isEqualTo(256);
        assertThat(picture.getHeight()).isEqualTo(256);
        // The middle square: red on the left, and white where it was see-through.
        assertThat(new Color(picture.getRGB(20, 128)).getGreen()).isLessThan(40);
        assertThat(new Color(picture.getRGB(235, 128)).getGreen()).isGreaterThan(220);

        var stranger = Person.join(this, "Quin");
        assertThat(fetch(stranger.browser(), address).statusCode()).isEqualTo(404);
        assertThat(fetch(new Browser(port, ORIGIN), address).statusCode()).isEqualTo(401);
        jdbc.update("INSERT INTO team_members (id, team_id, user_id, status, joined_at)"
                + " SELECT gen_random_uuid(), id, ?, 'active', now() FROM teams WHERE owner_user_id = ?",
                stranger.id(), person.id());
        assertThat(fetch(stranger.browser(), address).statusCode()).isEqualTo(200);

        // A new picture replaces the old, whose bytes go.
        var key = jdbc.queryForObject("SELECT storage_key FROM files WHERE owner_user_id = ?", String.class,
                person.id());
        var stored = Path.of(System.getProperty("STORAGE_PATH"), key);
        assertThat(Files.exists(stored)).isTrue();
        assertThat(upload(browser, "picture", png(40, 40)).statusCode()).isEqualTo(200);
        assertThat(Files.exists(stored)).isFalse();
        assertThat(fetch(browser, address).statusCode()).isEqualTo(404);
        var removed = browser.send("DELETE", "/api/v1/profile/avatar", null);
        assertThat(ok(removed).path("user").path("avatarUrl").isNull()).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM files WHERE owner_user_id = ?", Integer.class,
                person.id())).isZero();
    }

    @Test
    void refusesWhatIsNotAPicture() throws Exception {
        var browser = Person.join(this, "Ro").browser();
        var text = upload(browser, "picture", "<svg/>".getBytes(StandardCharsets.UTF_8));
        assertThat(text.statusCode()).isEqualTo(422);
        assertThat(text(text)).contains("JPEG, PNG or WebP");
        var large = upload(browser, "picture", new byte[5 * 1024 * 1024 + 10]);
        assertThat(large.statusCode()).as(text(large)).isEqualTo(422);
        assertThat(text(large)).contains("5 MB");
        var other = upload(browser, "photo", png(10, 10));
        assertThat(other.statusCode()).isEqualTo(422);
        assertThat(text(other)).contains("Choose a picture to upload.");
    }

    @Test
    void givesACopyOfOnesData() {
        var person = Person.join(this, "Cy");
        var answer = person.browser().get("/profile/export");
        var data = ok(answer);
        for (var section : new String[] {"exportedAt", "profile", "signInMethods", "passkeys", "consents", "sessions",
                "signIns", "securityActivity", "notifications", "notificationChoices", "teams"}) {
            assertThat(data.has(section)).as(section).isTrue();
        }
        assertThat(data.path("teams").get(0).path("role").asString()).isEqualTo("Team Owner");
        assertThat(data.path("consents").size()).isEqualTo(2);
        assertThat(answer.body()).doesNotContain("argon2").doesNotContain("tokenHash").doesNotContain("password_hash");
    }
}
