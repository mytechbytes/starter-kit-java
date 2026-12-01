package com.mytechbytes.starterkit.integration.push;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import com.mytechbytes.starterkit.integration.outbound.OutboundGuard;
import tools.jackson.databind.json.JsonMapper;

/**
 * The Web Push protocol: the message is encrypted for the one browser (RFC 8291), and the push service is shown who is
 * sending (VAPID, RFC 8292).
 */
public class WebPushSender implements PushSender {

    private static final int RECORD_SIZE = 4096;
    /** What fits in one record with its header, padding mark and tag. */
    public static final int MAX_PAYLOAD = 3000;
    private static final Duration TOKEN_LIFE = Duration.ofHours(12);

    private final PushKeys.Pair keys;
    private final String subject;
    private final OutboundGuard guard;
    private final JsonMapper json;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    /** {@code subject} is how a push service reaches whoever runs this: "mailto:…" or an https address. */
    public WebPushSender(PushKeys.Pair keys, String subject, OutboundGuard guard, JsonMapper json, Clock clock) {
        this.keys = keys;
        this.subject = subject;
        this.guard = guard;
        this.json = json;
        this.clock = clock;
    }

    @Override
    public Optional<String> publicKey() {
        return Optional.of(keys.publicText());
    }

    private record Receiver(URI endpoint, ECPublicKey key, byte[] secret) {
    }

    private Receiver receiver(Subscription to) throws Unusable {
        try {
            var endpoint = guard.check(to.endpoint());
            var key = PushKeys.publicKey(PushKeys.decode(to.p256dh()));
            var secret = PushKeys.decode(to.auth());
            if (secret.length != 16) {
                throw new Unusable("not a usable push subscription");
            }
            return new Receiver(endpoint, key, secret);
        } catch (OutboundGuard.Refused | GeneralSecurityException | IllegalArgumentException
                | NullPointerException e) {
            throw new Unusable("not a usable push subscription");
        }
    }

    @Override
    public void check(Subscription to) throws Unusable {
        receiver(to);
    }

    private static byte[] hmac(byte[] key, byte[] data) throws GeneralSecurityException {
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data);
    }

    /** HKDF with SHA-256, for no more than one block of output. */
    private static byte[] derive(byte[] material, byte[] salt, byte[] info, int size) throws GeneralSecurityException {
        var one = new byte[info.length + 1];
        System.arraycopy(info, 0, one, 0, info.length);
        one[info.length] = 1;
        return java.util.Arrays.copyOf(hmac(hmac(salt, material), one), size);
    }

    private static byte[] words(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    /** Encrypts a message for a browser, with a key pair and salt used once. */
    static byte[] seal(byte[] plain, ECPublicKey to, byte[] secret, ECPrivateKey from, byte[] sender, byte[] salt)
            throws GeneralSecurityException {
        var agreement = KeyAgreement.getInstance("ECDH");
        agreement.init(from);
        agreement.doPhase(to, true);
        var shared = agreement.generateSecret();
        var info = new ByteArrayOutputStream();
        info.writeBytes(words("WebPush: info\0"));
        info.writeBytes(PushKeys.point(to));
        info.writeBytes(sender);
        var material = derive(shared, secret, info.toByteArray(), 32);
        var key = derive(material, salt, words("Content-Encoding: aes128gcm\0"), 16);
        var nonce = derive(material, salt, words("Content-Encoding: nonce\0"), 12);
        var cipher = Cipher.getInstance("AES/GCM/NoPadding");
        var sealed = new ByteArrayOutputStream();
        // salt, record size, length of the sender's key, the key, then the record
        sealed.writeBytes(salt);
        sealed.writeBytes(ByteBuffer.allocate(4).putInt(RECORD_SIZE).array());
        sealed.write(sender.length);
        sealed.writeBytes(sender);
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        // The one record, marked as the last by a 2 after it.
        var record = java.util.Arrays.copyOf(plain, plain.length + 1);
        record[plain.length] = 2;
        sealed.writeBytes(cipher.doFinal(record));
        return sealed.toByteArray();
    }

    /** The header that shows who sends to the service behind an address. */
    private String authorization(URI endpoint) throws GeneralSecurityException {
        var claims = new LinkedHashMap<String, Object>();
        claims.put("aud", endpoint.getScheme() + "://" + endpoint.getRawAuthority());
        claims.put("exp", clock.instant().plus(TOKEN_LIFE).getEpochSecond());
        claims.put("sub", subject);
        var token = PushKeys.TEXT.encodeToString(words("{\"typ\":\"JWT\",\"alg\":\"ES256\"}")) + "."
                + PushKeys.TEXT.encodeToString(json.writeValueAsBytes(claims));
        var signer = Signature.getInstance("SHA256withECDSAinP1363Format");
        signer.initSign(keys.privateKey());
        signer.update(words(token));
        return "vapid t=" + token + "." + PushKeys.TEXT.encodeToString(signer.sign()) + ", k=" + keys.publicText();
    }

    @Override
    public void send(Subscription to, byte[] payload, Duration keep) throws Gone, Unusable, IOException {
        var receiver = receiver(to);
        if (payload.length > MAX_PAYLOAD) {
            throw new Unusable("the message is too long");
        }
        try {
            var generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            var once = generator.generateKeyPair();
            var salt = new byte[16];
            random.nextBytes(salt);
            var body = seal(payload, receiver.key(), receiver.secret(), (ECPrivateKey) once.getPrivate(),
                    PushKeys.point((ECPublicKey) once.getPublic()), salt);
            var status = guard.post(receiver.endpoint(), Map.of("Authorization", authorization(receiver.endpoint()),
                    "Content-Encoding", "aes128gcm", "Content-Type", "application/octet-stream",
                    "TTL", String.valueOf(keep.toSeconds())), body);
            if (status == 404 || status == 410) {
                throw new Gone();
            }
            if (status < 200 || status > 299) {
                throw new IOException("the push service " + receiver.endpoint().getHost() + " answered " + status);
            }
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("the message could not be encrypted", e);
        } catch (OutboundGuard.Refused e) {
            throw new Unusable("its address leads into a private network");
        } catch (IOException e) {
            // Said without the address, which works like a password.
            throw new IOException("the push service " + receiver.endpoint().getHost() + " could not be reached: "
                    + e.getClass().getSimpleName());
        }
    }
}
