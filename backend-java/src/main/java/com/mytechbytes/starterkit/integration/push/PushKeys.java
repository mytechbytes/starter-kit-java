package com.mytechbytes.starterkit.integration.push;

import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPrivateKeySpec;
import java.security.spec.ECPublicKeySpec;
import java.util.Arrays;
import java.util.Base64;

import org.bouncycastle.jce.ECNamedCurveTable;

/** Keys on the curve P-256, in the forms Web Push writes them: unpadded base64url. */
public final class PushKeys {

    static final Base64.Encoder TEXT = Base64.getUrlEncoder().withoutPadding();

    /** This application's keys: the private one, and the public point browsers are given. */
    public record Pair(ECPrivateKey privateKey, byte[] publicPoint) {

        public String publicText() {
            return TEXT.encodeToString(publicPoint);
        }

        @Override
        public String toString() {
            return "Pair[hidden]";
        }
    }

    private PushKeys() {
    }

    /** Browsers differ in whether they pad. */
    static byte[] decode(String text) {
        return Base64.getUrlDecoder().decode(text.replaceAll("=+$", ""));
    }

    private static ECParameterSpec curve() throws GeneralSecurityException {
        var generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        return ((ECPublicKey) generator.generateKeyPair().getPublic()).getParams();
    }

    private static byte[] fixed(BigInteger value) {
        var bytes = value.toByteArray();
        var out = new byte[32];
        var length = Math.min(bytes.length, 32);
        System.arraycopy(bytes, bytes.length - length, out, 32 - length, length);
        return out;
    }

    /** The uncompressed form of a public point: 4, then x and y. */
    static byte[] point(ECPublicKey key) {
        var out = new byte[65];
        out[0] = 4;
        System.arraycopy(fixed(key.getW().getAffineX()), 0, out, 1, 32);
        System.arraycopy(fixed(key.getW().getAffineY()), 0, out, 33, 32);
        return out;
    }

    /** A public key from its uncompressed form, refused if it is not a point of the curve. */
    static ECPublicKey publicKey(byte[] point) throws GeneralSecurityException {
        if (point.length != 65 || point[0] != 4) {
            throw new GeneralSecurityException("not an uncompressed point");
        }
        try {
            ECNamedCurveTable.getParameterSpec("secp256r1").getCurve().decodePoint(point);
        } catch (IllegalArgumentException e) {
            throw new GeneralSecurityException("not a point of the curve", e);
        }
        var at = new ECPoint(new BigInteger(1, Arrays.copyOfRange(point, 1, 33)),
                new BigInteger(1, Arrays.copyOfRange(point, 33, 65)));
        return (ECPublicKey) KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(at, curve()));
    }

    /** Reads a private key: 32 bytes in base64url, as {@link #make} writes them. */
    public static Pair parse(String text) throws GeneralSecurityException {
        byte[] raw;
        try {
            raw = decode(text);
        } catch (IllegalArgumentException e) {
            throw new GeneralSecurityException("not base64url", e);
        }
        var parameters = ECNamedCurveTable.getParameterSpec("secp256r1");
        var d = raw.length == 32 ? new BigInteger(1, raw) : BigInteger.ZERO;
        if (d.signum() <= 0 || d.compareTo(parameters.getN()) >= 0) {
            throw new GeneralSecurityException("a push key is 32 bytes in base64url");
        }
        var key = (ECPrivateKey) KeyFactory.getInstance("EC").generatePrivate(new ECPrivateKeySpec(d, curve()));
        return new Pair(key, parameters.getG().multiply(d).normalize().getEncoded(false));
    }

    /** A new private key. */
    public static String make() {
        try {
            var generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            var key = (ECPrivateKey) generator.generateKeyPair().getPrivate();
            return TEXT.encodeToString(fixed(key.getS()));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
