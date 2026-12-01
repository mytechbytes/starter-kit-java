package com.mytechbytes.starterkit;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stands for a device that holds one passkey, and answers as a browser would pass it on: with the same bytes, signed
 * with its own key.
 */
class Authenticator {

    private static final Base64.Encoder TEXT = Base64.getUrlEncoder().withoutPadding();
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int PRESENT = 0x01;
    private static final int VERIFIED = 0x04;
    private static final int ATTESTED = 0x40;

    private final KeyPair keys;
    private final byte[] id = new byte[32];
    private byte[] handle;
    /** What a device says of its user, and how often it has been used: a test may lie. */
    boolean verifiesUser = true;
    int counter = 1;
    String origin = IntegrationTest.ORIGIN;

    Authenticator() {
        new SecureRandom().nextBytes(id);
        try {
            var generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            keys = generator.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    // CBOR (RFC 8949), as much of it as a passkey needs.
    private static void head(ByteArrayOutputStream out, int major, long value) {
        if (value < 24) {
            out.write((int) (major << 5 | value));
        } else if (value < 256) {
            out.write(major << 5 | 24);
            out.write((int) value);
        } else {
            out.write(major << 5 | 25);
            out.write((int) (value >> 8));
            out.write((int) value);
        }
    }

    private static void write(ByteArrayOutputStream out, Object value) {
        switch (value) {
            case Integer n when n >= 0 -> head(out, 0, n);
            case Integer n -> head(out, 1, -1L - n);
            case byte[] bytes -> {
                head(out, 2, bytes.length);
                out.writeBytes(bytes);
            }
            case String text -> {
                var bytes = text.getBytes(StandardCharsets.UTF_8);
                head(out, 3, bytes.length);
                out.writeBytes(bytes);
            }
            case Map<?, ?> map -> {
                head(out, 5, map.size());
                map.forEach((k, v) -> {
                    write(out, k);
                    write(out, v);
                });
            }
            default -> throw new IllegalArgumentException(value.getClass().getName());
        }
    }

    private static byte[] cbor(Object value) {
        var out = new ByteArrayOutputStream();
        write(out, value);
        return out.toByteArray();
    }

    private static byte[] coordinate(BigInteger value) {
        var bytes = value.toByteArray();
        var out = new byte[32];
        var from = Math.max(0, bytes.length - 32);
        System.arraycopy(bytes, from, out, 32 - (bytes.length - from), bytes.length - from);
        return out;
    }

    private byte[] data(String host, int flags, byte[] attested) {
        var out = new ByteArrayOutputStream();
        out.writeBytes(sha256(host.getBytes(StandardCharsets.UTF_8)));
        out.write(flags | PRESENT | (verifiesUser ? VERIFIED : 0));
        out.writeBytes(ByteBuffer.allocate(4).putInt(counter).array());
        out.writeBytes(attested);
        return out.toByteArray();
    }

    private byte[] client(String type, String challenge) {
        var data = new LinkedHashMap<String, Object>();
        data.put("type", type);
        data.put("challenge", challenge);
        data.put("origin", origin);
        data.put("crossOrigin", false);
        return JSON.writeValueAsBytes(data);
    }

    private Map<String, Object> credential(Map<String, Object> response) {
        var out = new LinkedHashMap<String, Object>();
        out.put("id", TEXT.encodeToString(id));
        out.put("rawId", TEXT.encodeToString(id));
        out.put("type", "public-key");
        out.put("clientExtensionResults", Map.of());
        out.put("response", response);
        return out;
    }

    /** The answer to a question asking for a new passkey: {@code options} as the server sent them. */
    Map<String, Object> make(JsonNode options) {
        var key = options.path("publicKey");
        handle = Base64.getUrlDecoder().decode(key.path("user").path("id").asString());
        var point = ((ECPublicKey) keys.getPublic()).getW();
        var cose = new LinkedHashMap<Integer, Object>();
        cose.put(1, 2); // an elliptic curve key
        cose.put(3, -7); // ECDSA with SHA-256
        cose.put(-1, 1); // P-256
        cose.put(-2, coordinate(point.getAffineX()));
        cose.put(-3, coordinate(point.getAffineY()));
        var attested = new ByteArrayOutputStream();
        attested.writeBytes(new byte[16]); // no make of device named
        attested.writeBytes(ByteBuffer.allocate(2).putShort((short) id.length).array());
        attested.writeBytes(id);
        attested.writeBytes(cbor(cose));
        var statement = new LinkedHashMap<String, Object>();
        statement.put("fmt", "none");
        statement.put("attStmt", Map.of());
        statement.put("authData", data(key.path("rp").path("id").asString(), ATTESTED, attested.toByteArray()));
        var response = new LinkedHashMap<String, Object>();
        response.put("clientDataJSON",
                TEXT.encodeToString(client("webauthn.create", key.path("challenge").asString())));
        response.put("attestationObject", TEXT.encodeToString(cbor(statement)));
        response.put("transports", java.util.List.of("internal"));
        return credential(response);
    }

    /** The answer to a question asking for this passkey. */
    Map<String, Object> answer(JsonNode options) {
        var key = options.path("publicKey");
        var client = client("webauthn.get", key.path("challenge").asString());
        var data = data(key.path("rpId").asString(), 0, new byte[0]);
        var signed = Arrays.copyOf(data, data.length + 32);
        System.arraycopy(sha256(client), 0, signed, data.length, 32);
        byte[] signature;
        try {
            var signer = Signature.getInstance("SHA256withECDSA");
            signer.initSign(keys.getPrivate());
            signer.update(signed);
            signature = signer.sign();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
        var response = new LinkedHashMap<String, Object>();
        response.put("clientDataJSON", TEXT.encodeToString(client));
        response.put("authenticatorData", TEXT.encodeToString(data));
        response.put("signature", TEXT.encodeToString(signature));
        response.put("userHandle", TEXT.encodeToString(handle));
        return credential(response);
    }
}
