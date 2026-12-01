package com.mytechbytes.starterkit.integration.storage;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.mytechbytes.starterkit.config.Settings;

/**
 * Object storage that speaks the S3 protocol: Amazon S3 and the many services like it. Requests are signed as AWS
 * Signature Version 4 describes, for the few things asked of a bucket here.
 */
public class S3FileStore implements FileStore {

    /** More than any file the application keeps; reading stops there. */
    private static final int MAX_OBJECT = 32 << 20;
    /** How often a request is made before giving up. Every one asked here may safely be made again. */
    private static final int TRIES = 3;
    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.ROOT).withZone(ZoneOffset.UTC);
    private static final Pattern CODE = Pattern.compile("<Code>([A-Za-z]{1,100})</Code>");

    private final Settings.S3 bucket;
    private final Clock clock;
    private final Duration firstPause;
    // A signature is for one host: following elsewhere would only be refused, less clearly.
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NEVER).version(HttpClient.Version.HTTP_1_1).build();

    public S3FileStore(Settings.S3 bucket, Clock clock) {
        this(bucket, clock, Duration.ofMillis(200));
    }

    S3FileStore(Settings.S3 bucket, Clock clock, Duration firstPause) {
        this.bucket = bucket;
        this.clock = clock;
        this.firstPause = firstPause;
    }

    /** Where an object is, or the bucket itself for an empty key. */
    URI address(String key) {
        var endpoint = bucket.endpoint();
        var host = endpoint.getHost();
        var port = endpoint.getPort();
        if (port == (endpoint.getScheme().equals("https") ? 443 : 80)) {
            port = -1;
        }
        if (!bucket.pathStyle()) {
            host = bucket.bucket() + "." + host;
        }
        var path = new StringBuilder("/");
        if (bucket.pathStyle()) {
            path.append(bucket.bucket());
            if (!key.isEmpty()) {
                path.append('/');
            }
        }
        if (!key.isEmpty()) {
            path.append(bucket.prefix()).append(key);
        }
        return URI.create(endpoint.getScheme() + "://" + host + (port < 0 ? "" : ":" + port) + escaped(path.toString()));
    }

    /**
     * A path as a signature counts it: all but letters, digits, "-", "_", ".", "~" and "/" as percent and two
     * capitals.
     */
    private static String escaped(String path) {
        var out = new StringBuilder();
        for (var b : path.getBytes(StandardCharsets.UTF_8)) {
            var c = (char) (b & 0xff);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || "-_.~/".indexOf(c) >= 0) {
                out.append(c);
            } else {
                out.append(String.format(Locale.ROOT, "%%%02X", (int) c));
            }
        }
        return out.toString();
    }

    private static String hashed(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] keyed(byte[] key, String data) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The headers a request is sent with: those given, the date, the body's hash and the Authorization header, which
     * signs all of them and the host. The requests made here have no query.
     */
    Map<String, String> signed(String method, URI address, Map<String, String> headers, byte[] body, Instant at) {
        var stamp = STAMP.format(at);
        var day = stamp.substring(0, 8);
        var payload = hashed(body);
        var sent = new LinkedHashMap<>(headers);
        sent.put("X-Amz-Date", stamp);
        sent.put("X-Amz-Content-Sha256", payload);

        var counted = new TreeMap<String, String>();
        counted.put("host", address.getRawAuthority());
        sent.forEach((name, value) -> counted.put(name.toLowerCase(Locale.ROOT), value.strip()));
        var names = String.join(";", counted.keySet());
        var lines = counted.entrySet().stream().map(e -> e.getKey() + ":" + e.getValue() + "\n")
                .collect(Collectors.joining());
        var canonical = String.join("\n", method, address.getRawPath(), "", lines, names, payload);
        var scope = day + "/" + bucket.region() + "/s3/aws4_request";
        var toSign = String.join("\n", "AWS4-HMAC-SHA256", stamp, scope,
                hashed(canonical.getBytes(StandardCharsets.UTF_8)));
        var key = keyed(keyed(keyed(keyed(("AWS4" + bucket.secretKey()).getBytes(StandardCharsets.UTF_8), day),
                bucket.region()), "s3"), "aws4_request");
        sent.put("Authorization", "AWS4-HMAC-SHA256 Credential=" + bucket.accessKey() + "/" + scope
                + ",SignedHeaders=" + names + ",Signature=" + HexFormat.of().formatHex(keyed(key, toSign)));
        return sent;
    }

    private record Answer(int status, byte[] body, long length) {
    }

    /** An answer that is not a success. */
    private static final class Refused extends IOException {
        private final int status;
        private final String code;

        Refused(int status, String code) {
            super("file storage answered " + status + (code.isEmpty() ? "" : " " + code));
            this.status = status;
            this.code = code;
        }

        /** Whether there is no such object. A bucket that is not there is a fault, not an absent file. */
        boolean absent() {
            return status == 404 && !code.equals("NoSuchBucket");
        }
    }

    private Answer once(String method, String key, byte[] body) throws IOException, InterruptedException {
        var address = address(key);
        var request = HttpRequest.newBuilder(address).timeout(Duration.ofSeconds(30)).method(method,
                body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body));
        signed(method, address, Map.of(), body == null ? new byte[0] : body, clock.instant())
                .forEach(request::header);
        var response = client.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream in = response.body()) {
            var status = response.statusCode();
            if (status >= 200 && status < 300) {
                var data = in.readNBytes(MAX_OBJECT + 1);
                if (data.length > MAX_OBJECT) {
                    throw new Refused(status, "TooLarge");
                }
                return new Answer(status, data, response.headers().firstValueAsLong("Content-Length").orElse(-1));
            }
            // A body that is not the service's usual XML leaves the status to speak.
            var said = CODE.matcher(new String(in.readNBytes(64 << 10), StandardCharsets.UTF_8));
            throw new Refused(status, said.find() ? said.group(1) : "");
        }
    }

    /** Makes a request, trying again after a fault of the network or the service. */
    private Answer ask(String method, String key, byte[] body) throws IOException {
        for (var attempt = 1; ; attempt++) {
            try {
                try {
                    return once(method, key, body);
                } catch (Refused refusal) {
                    if ((refusal.status < 500 && refusal.status != 429) || attempt == TRIES) {
                        throw refusal;
                    }
                } catch (IOException e) {
                    if (attempt == TRIES) {
                        throw e;
                    }
                }
                Thread.sleep(firstPause.multipliedBy((long) attempt * attempt));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("interrupted while asking the file storage", e);
            }
        }
    }

    @Override
    public void put(String key, byte[] data) throws IOException {
        ask("PUT", FileStore.checked(key), data);
    }

    @Override
    public Optional<byte[]> read(String key) throws IOException {
        try {
            return Optional.of(ask("GET", FileStore.checked(key), null).body());
        } catch (Refused refusal) {
            if (refusal.absent()) {
                return Optional.empty();
            }
            throw refusal;
        }
    }

    @Override
    public OptionalLong size(String key) throws IOException {
        try {
            return OptionalLong.of(ask("HEAD", FileStore.checked(key), null).length());
        } catch (Refused refusal) {
            // An answer to HEAD has no body to say which thing is absent: the bucket is looked at when copying starts.
            if (refusal.absent()) {
                return OptionalLong.empty();
            }
            throw refusal;
        }
    }

    @Override
    public void delete(String key) throws IOException {
        try {
            ask("DELETE", FileStore.checked(key), null);
        } catch (Refused refusal) {
            if (!refusal.absent()) {
                throw refusal;
            }
        }
    }

    /** The bucket is there and the keys may use it. */
    @Override
    public void check() throws IOException {
        ask("HEAD", "", null);
    }
}
