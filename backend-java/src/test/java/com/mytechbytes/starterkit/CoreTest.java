package com.mytechbytes.starterkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import com.mytechbytes.starterkit.command.Upkeep;
import com.mytechbytes.starterkit.common.crypto.Reencryption;
import com.mytechbytes.starterkit.common.crypto.SecretBox;
import com.mytechbytes.starterkit.common.retention.Retention;
import com.mytechbytes.starterkit.files.service.FileMoves;
import com.mytechbytes.starterkit.integration.storage.FileStore;
import com.mytechbytes.starterkit.integration.storage.LocalFileStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;

/** What keeps an installation in order: old records go, the key can be changed and files moved. */
class CoreTest extends IntegrationTest {

    @Autowired
    private Retention retention;

    @Autowired
    private List<Reencryption> encrypted;

    @Autowired
    private SecretBox box;

    @Autowired
    private FileMoves moves;

    @Autowired
    private FileStore store;

    private int count(String query, Object... values) {
        return jdbc.queryForObject("SELECT count(*) FROM " + query, Integer.class, values);
    }

    @Test
    void recordsKeptLongEnoughGoAndTheRestStay() {
        var person = Person.join(this, "Ancient");
        var id = person.id();
        jdbc.update("INSERT INTO login_history (id, user_id, method, success, failure_reason, created_at) VALUES "
                + "(gen_random_uuid(), ?, 'password', false, 'old', now() - interval '400 days')", id);
        jdbc.update("INSERT INTO notifications (id, user_id, category, event_type, title, body, created_at) VALUES "
                + "(gen_random_uuid(), ?, 'account', 'old', 'Old', 'Old', now() - interval '400 days')", id);
        jdbc.update("UPDATE notification_deliveries SET status = 'sent', created_at = now() - interval '100 days' "
                + "WHERE user_id = ?", id);
        jdbc.update("UPDATE email_verifications SET expires_at = now() - interval '40 days' WHERE user_id = ?", id);
        var audited = count("audit_logs");

        var removed = retention.prune();

        assertThat(removed.keySet()).contains("codes", "email links", "password links",
                "invitations to the application", "sessions", "sign-ins", "messages", "notifications",
                "team invitations");
        assertThat(removed.get("sign-ins")).isPositive();
        assertThat(count("login_history WHERE user_id = ? AND failure_reason = 'old'", id)).isZero();
        assertThat(count("login_history WHERE user_id = ?", id)).isPositive();
        assertThat(count("notifications WHERE user_id = ? AND event_type = 'old'", id)).isZero();
        assertThat(count("notification_deliveries WHERE user_id = ?", id)).isZero();
        assertThat(count("email_verifications WHERE user_id = ?", id)).isZero();
        assertThat(count("user_sessions WHERE user_id = ?", id)).isPositive();
        assertThat(count("audit_logs")).isGreaterThanOrEqualTo(audited);
        // The sign-in goes on.
        assertThat(person.browser().get("/auth/me").statusCode()).isEqualTo(200);
    }

    /** A value as the program seals it, under a key of one's choosing. */
    private static byte[] sealed(String hexKey, byte[] plain, byte[] context) throws GeneralSecurityException {
        var nonce = new byte[12];
        new java.security.SecureRandom().nextBytes(nonce);
        var cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(HexFormat.of().parseHex(hexKey), "AES"),
                new GCMParameterSpec(128, nonce));
        cipher.updateAAD(context);
        var body = cipher.doFinal(plain);
        var out = Arrays.copyOf(nonce, 12 + body.length);
        System.arraycopy(body, 0, out, 12, body.length);
        return out;
    }

    private String run(int expected) {
        var said = new ByteArrayOutputStream();
        assertThat(Upkeep.reencrypt(encrypted, new PrintStream(said))).as(said.toString()).isEqualTo(expected);
        return said.toString();
    }

    @Test
    void whatWasSealedUnderAnEarlierKeyMovesToTheFirst() throws GeneralSecurityException {
        var person = Person.join(this, "Rekeyed");
        var secret = body(person.browser().post("/security/mfa/setup",
                json.writeValueAsString(Map.of("currentPassword", Person.PASSWORD)))).path("secret").asString();
        assertThat(person.browser().post("/security/mfa/enable",
                json.writeValueAsString(Map.of("code", Person.code(secret, 0)))).statusCode()).isEqualTo(200);
        var context = ("totp:" + person.id()).getBytes(StandardCharsets.UTF_8);
        var current = jdbc.queryForObject("SELECT totp_secret_encrypted FROM user_security_settings WHERE user_id = ?",
                byte[].class, person.id());
        var old = sealed(EARLIER_KEY, box.open(current, context), context);
        jdbc.update("UPDATE user_security_settings SET totp_secret_encrypted = ? WHERE user_id = ?", old, person.id());

        assertThat(run(0)).contains("authenticator secrets: 1 moved");

        var moved = jdbc.queryForObject("SELECT totp_secret_encrypted FROM user_security_settings WHERE user_id = ?",
                byte[].class, person.id());
        assertThat(moved).isNotEqualTo(old);
        assertThat(box.underFirstKey(moved, context)).isEmpty();
        // It can be run again, and finds nothing to do.
        assertThat(run(0)).contains("authenticator secrets: 0 moved");

        var broken = UUID.randomUUID();
        jdbc.update("INSERT INTO notification_deliveries (id, channel, destination, event_type, content_encrypted, "
                + "status) VALUES (?, 'email', 'x@example.com', 'x', ?, 'failed')", broken, new byte[40]);
        try {
            assertThat(run(1)).contains(broken.toString());
        } finally {
            jdbc.update("DELETE FROM notification_deliveries WHERE id = ?", broken);
        }
    }

    @Test
    void filesAreCopiedToAnotherStoreOnce(@TempDir Path folder) throws IOException {
        var person = Person.join(this, "Mover");
        var picture = java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR4"
                + "2mP8z8BQDwAEhQGAhWTMWQAAAABJRU5ErkJggg==");
        var key = "avatar/copy-" + UUID.randomUUID() + ".jpg";
        store.put(key, picture);
        jdbc.update("INSERT INTO files (id, owner_user_id, kind, storage_key, content_type, size_bytes) VALUES "
                + "(gen_random_uuid(), ?, 'avatar', ?, 'image/jpeg', ?)", person.id(), key, picture.length);
        var other = new LocalFileStore(folder);
        var first = moves.copy(store, other);
        assertThat(first.copied()).isPositive();
        assertThat(first.missing()).doesNotContain(key);
        assertThat(other.read(key)).hasValue(picture);
        var again = moves.copy(store, other);
        assertThat(again.copied()).isZero();
        assertThat(again.already()).isEqualTo(first.copied() + first.already());
        // A file in neither place is named.
        store.delete(key);
        assertThat(moves.copy(store, new LocalFileStore(folder.resolve("empty"))).missing()).contains(key);
    }
}
