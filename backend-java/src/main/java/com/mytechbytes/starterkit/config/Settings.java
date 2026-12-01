package com.mytechbytes.starterkit.config;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.ECPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

import com.mytechbytes.starterkit.common.web.AddressRange;
import com.mytechbytes.starterkit.integration.push.PushKeys;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;

/**
 * Everything the application takes from outside, read once at the start. Every problem is reported, not only the first,
 * and a mistake stops the start. docs in README.md describe each variable.
 */
public record Settings(
        Environment environment,
        String appOrigin,
        Database database,
        String redisUrl,
        Listen http,
        /* null: metrics are answered nowhere. */
        Listen metrics,
        String logLevel,
        List<AddressRange> trustedProxies,
        Duration shutdownTimeout,
        String release,
        /* null: faults are only logged. */
        ErrorService errorService,
        /* Empty: nothing is traced. */
        String traceEndpoint,
        double traceRatio,
        Secrets secrets,
        Mail mail,
        Sms sms,
        Providers providers,
        Storage storage,
        /* null: nobody is asked to show they are a person. */
        Turnstile turnstile,
        /* null: browsers are not pushed to. */
        Push push,
        /* Lets webhooks go to a stand-in on a developer's machine; never in production. */
        boolean webhooksAllowPrivate,
        /* null: money is not taken online. */
        Razorpay razorpay) {

    /** Never every setting at once: some hold passwords, such as the cache's address. */
    @Override
    public String toString() {
        return "Settings[" + environment + " " + appOrigin + "]";
    }

    /**
     * What browser notifications are sent with. subject is how a push service reaches whoever runs this; allowPrivate
     * lets them go to a stand-in on a developer's machine.
     */
    public record Push(PushKeys.Pair keys, String subject, boolean allowPrivate) {
    }

    /** Where uploaded files are kept: a folder, or, where s3 is not null, a bucket of object storage. */
    public record Storage(String path, S3 s3) {
    }

    /**
     * A bucket of S3-compatible storage. With pathStyle the bucket is named in the path rather than the host name;
     * prefix goes before every key.
     */
    public record S3(URI endpoint, String region, String bucket, String accessKey, String secretKey, boolean pathStyle,
            String prefix) {
        @Override
        public String toString() {
            return "S3[" + endpoint + " " + bucket + "]";
        }
    }

    /** Cloudflare Turnstile's keys. verifyUrl is empty for Cloudflare's own address; tests stand in with it. */
    /** The account money is taken through online. {@code recurring} says it may charge saved cards. */
    public record Razorpay(String keyId, String keySecret, String webhookSecret, String apiUrl, boolean recurring) {
        @Override
        public String toString() {
            return "Razorpay[" + apiUrl + "]"; // never a key or a secret
        }
    }

    public record Turnstile(String siteKey, String secretKey, String verifyUrl) {
        @Override
        public String toString() {
            return "Turnstile[" + siteKey + "]";
        }
    }

    /**
     * authSecret signs access tokens and keys the hashes of codes and identifiers. encryptionKey protects what is stored
     * encrypted; losing it loses that data. otherKeys can still open what they protected while the key is changed.
     */
    public record Secrets(byte[] authSecret, byte[] encryptionKey, List<byte[]> otherKeys) {
        @Override
        public String toString() {
            return "Secrets[hidden]";
        }
    }

    /** How email is sent. tls is "starttls", "tls" or, outside production, "none". */
    public record Mail(String host, int port, String tls, String username, String password, String from) {
        @Override
        public String toString() {
            return "Mail[" + host + ":" + port + " " + tls + "]";
        }
    }

    /**
     * How text messages are sent: provider is "", "mailpit", "twilio" or "webhook". With none, signing in by mobile
     * number is not offered. No allowed countries means every country.
     */
    public record Sms(String provider, String defaultCountry, List<String> allowedCountries, String twilioAccountSid,
            String twilioAuthToken, String twilioFrom, String webhookUrl, String webhookToken) {
        @Override
        public String toString() {
            return "Sms[" + provider + "]";
        }
    }

    /** The identity providers people may sign in with. One without credentials is null and is not offered. */
    public record Providers(OAuthClient google, MicrosoftClient microsoft, AppleClient apple) {
    }

    /** This application's registration at a provider. */
    public record OAuthClient(String clientId, String clientSecret) {
        @Override
        public String toString() {
            return "OAuthClient[" + clientId + "]";
        }
    }

    /** tenant says who may sign in: "common", "organizations", "consumers" or one tenant's id. */
    public record MicrosoftClient(String clientId, String clientSecret, String tenant) {
        @Override
        public String toString() {
            return "MicrosoftClient[" + clientId + " " + tenant + "]";
        }
    }

    /** What Apple's signed client secret is made from. */
    public record AppleClient(String clientId, String teamId, String keyId, ECPrivateKey privateKey) {
        @Override
        public String toString() {
            return "AppleClient[" + clientId + "]";
        }
    }

    public enum Environment { DEVELOPMENT, TEST, PRODUCTION }

    /** Where the database is, and who the application is there. */
    public record Database(String jdbcUrl, String user, String password) {
        @Override
        public String toString() {
            return "Database[" + jdbcUrl.replaceFirst("\\?.*", "") + "]"; // never the password
        }
    }

    /** An address to listen on; an empty host means every address. */
    public record Listen(String host, int port) {
    }

    /** An error tracking service that speaks Sentry's protocol. */
    public record ErrorService(URI endpoint, String key) {
        @Override
        public String toString() {
            return "ErrorService[" + endpoint + "]";
        }
    }

    /** Says everything that is wrong with the settings. It never repeats a value that may hold a secret. */
    public static final class Invalid extends RuntimeException {
        private final transient List<String> problems;

        Invalid(List<String> problems) {
            super("configuration: " + String.join("; ", problems));
            this.problems = List.copyOf(problems);
        }

        public List<String> problems() {
            return problems;
        }
    }

    public boolean production() {
        return environment == Environment.PRODUCTION;
    }

    private static final Pattern DURATION = Pattern.compile("([0-9]{1,6})(ms|s|m)");

    public static Settings load(Function<String, String> variable) {
        var read = new Reader(variable);

        // Production unless said otherwise, so that forgetting the variable never loosens anything.
        var environment = switch (read.value("APP_ENV", "production")) {
            case "development" -> Environment.DEVELOPMENT;
            case "test" -> Environment.TEST;
            case "production" -> Environment.PRODUCTION;
            default -> {
                read.fail("APP_ENV", "must be development, test or production");
                yield Environment.PRODUCTION;
            }
        };
        var production = environment == Environment.PRODUCTION;

        var origin = read.required("APP_ORIGIN").replaceAll("/+$", "");
        if (!origin.isEmpty()) {
            var uri = parse(origin);
            if (uri == null || uri.getHost() == null || !isWeb(uri) || !uri.getRawPath().isEmpty()
                    || uri.getRawQuery() != null || uri.getRawFragment() != null || uri.getRawUserInfo() != null) {
                read.fail("APP_ORIGIN", "must be an origin such as https://app.example.com");
            } else if (production && !uri.getScheme().equals("https")) {
                read.fail("APP_ORIGIN", "must use https in production");
            }
        }

        var database = database(read);

        var redis = read.required("REDIS_URL");
        if (!redis.isEmpty()) {
            var uri = parse(redis);
            if (uri == null || uri.getHost() == null
                    || !(uri.getScheme().equals("redis") || uri.getScheme().equals("rediss"))) {
                read.fail("REDIS_URL", "must be an address such as redis://:password@host:6379/0");
            }
        }

        var http = listen(read, "HTTP_ADDR", read.value("HTTP_ADDR", ":8080"));
        Listen metrics = null;
        var metricsAddress = read.value("METRICS_ADDR", "");
        if (!metricsAddress.isEmpty()) {
            metrics = listen(read, "METRICS_ADDR", metricsAddress);
            if (metrics != null && http != null && metrics.port() != 0 && metrics.port() == http.port()) {
                read.fail("METRICS_ADDR", "must not be the address requests are answered on: metrics are not for everyone");
            }
        }

        var level = read.value("LOG_LEVEL", "info").toLowerCase();
        if (!List.of("debug", "info", "warn", "error").contains(level)) {
            read.fail("LOG_LEVEL", "must be debug, info, warn or error");
        }

        var proxies = new ArrayList<AddressRange>();
        for (var entry : read.value("TRUSTED_PROXIES", "").split(",")) {
            if (entry.isBlank()) {
                continue;
            }
            AddressRange.parse(entry.strip()).ifPresentOrElse(proxies::add, () -> read.fail("TRUSTED_PROXIES",
                    "holds an entry which is not an address range such as 10.0.0.0/8"));
        }

        var shutdown = Duration.ofSeconds(15);
        var form = DURATION.matcher(read.value("SHUTDOWN_TIMEOUT", "15s"));
        if (form.matches() && Long.parseLong(form.group(1)) > 0) {
            var amount = Long.parseLong(form.group(1));
            shutdown = switch (form.group(2)) {
                case "ms" -> Duration.ofMillis(amount);
                case "s" -> Duration.ofSeconds(amount);
                default -> Duration.ofMinutes(amount);
            };
        } else {
            read.fail("SHUTDOWN_TIMEOUT", "must be a positive duration such as 15s");
        }

        ErrorService errors = null;
        var dsn = read.value("ERROR_REPORTING_DSN", "");
        if (!dsn.isEmpty()) {
            errors = errorService(dsn);
            if (errors == null) {
                read.fail("ERROR_REPORTING_DSN", "is not a DSN such as https://key@errors.example.com/1");
            } else if (production && !dsn.startsWith("https://")) {
                read.fail("ERROR_REPORTING_DSN", "must use https in production");
            }
        }

        var traces = read.value("OTEL_EXPORTER_OTLP_ENDPOINT", "").replaceAll("/+$", "");
        if (!traces.isEmpty()) {
            var uri = parse(traces);
            if (uri == null || uri.getHost() == null || !isWeb(uri) || uri.getRawUserInfo() != null) {
                read.fail("OTEL_EXPORTER_OTLP_ENDPOINT", "must be an address such as http://collector:4318");
            }
        }
        var ratio = 0.1;
        try {
            ratio = Double.parseDouble(read.value("TRACE_SAMPLE_RATIO", "0.1"));
        } catch (NumberFormatException e) {
            ratio = -1;
        }
        if (!(ratio >= 0 && ratio <= 1)) {
            read.fail("TRACE_SAMPLE_RATIO", "must be a number from 0 to 1");
        }

        var secrets = secrets(read);
        var mail = mail(read, production);
        var sms = sms(read, production);
        var providers = providers(read);
        var storage = storage(read, environment == Environment.PRODUCTION);
        var turnstile = turnstile(read, environment == Environment.PRODUCTION);
        var push = push(read, environment == Environment.PRODUCTION);
        var webhooksAllowPrivate = webhooks(read, environment == Environment.PRODUCTION);
        var razorpay = razorpay(read, environment == Environment.PRODUCTION);

        if (!read.problems.isEmpty()) {
            throw new Invalid(read.problems);
        }
        return new Settings(environment, origin, database, redis, http, metrics, level, List.copyOf(proxies), shutdown,
                read.value("APP_VERSION", ""), errors, traces, ratio, secrets, mail, sms, providers,
                storage, turnstile, push, webhooksAllowPrivate, razorpay);
    }

    private static Secrets secrets(Reader read) {
        var auth = read.required("AUTH_SECRET");
        if (!auth.isEmpty() && auth.length() < 32) {
            read.fail("AUTH_SECRET", "must be at least 32 characters");
        }
        var key = read.required("ENCRYPTION_KEY");
        byte[] decoded = key.isEmpty() ? null : key32(key);
        if (!key.isEmpty() && decoded == null) {
            read.fail("ENCRYPTION_KEY", "must be 64 hexadecimal characters (32 bytes)");
        }
        var others = new ArrayList<byte[]>();
        for (var entry : read.value("ENCRYPTION_OTHER_KEYS", "").split(",")) {
            if (entry.isBlank()) {
                continue;
            }
            var other = key32(entry.strip());
            if (other == null) {
                // Never repeated: it may be nearly a key.
                read.fail("ENCRYPTION_OTHER_KEYS", "must be keys of 64 hexadecimal characters, separated by commas");
            } else {
                others.add(other);
            }
        }
        return new Secrets(auth.getBytes(StandardCharsets.UTF_8), decoded, List.copyOf(others));
    }

    private static byte[] key32(String hex) {
        try {
            var bytes = HexFormat.of().parseHex(hex);
            return bytes.length == 32 ? bytes : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static Mail mail(Reader read, boolean production) {
        var host = read.required("SMTP_HOST");
        var from = read.required("MAIL_FROM");
        var tls = read.value("SMTP_TLS", "starttls");
        switch (tls) {
            case "starttls", "tls" -> { }
            case "none" -> {
                if (production) {
                    read.fail("SMTP_TLS", "must be starttls or tls in production");
                }
            }
            default -> read.fail("SMTP_TLS", "must be starttls, tls or none");
        }
        var port = 587;
        try {
            port = Integer.parseInt(read.value("SMTP_PORT", "587"));
        } catch (NumberFormatException e) {
            port = 0;
        }
        if (port < 1 || port > 65535) {
            read.fail("SMTP_PORT", "must be a port number");
        }
        if (!from.isEmpty()) {
            try {
                new InternetAddress(from, true);
            } catch (AddressException e) {
                read.fail("MAIL_FROM", "must be an address such as Starter Kit <no-reply@example.com>");
            }
        }
        return new Mail(host, port, tls, read.value("SMTP_USERNAME", ""), read.value("SMTP_PASSWORD", ""), from);
    }

    private static final Pattern COUNTRY = Pattern.compile("[A-Z]{2}");
    private static final Pattern TENANT = Pattern.compile(
            "common|organizations|consumers|[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    private static Sms sms(Reader read, boolean production) {
        var provider = read.value("SMS_PROVIDER", "");
        var country = read.value("SMS_DEFAULT_COUNTRY", "US").toUpperCase(Locale.ROOT);
        if (!COUNTRY.matcher(country).matches()) {
            read.fail("SMS_DEFAULT_COUNTRY", "must be a two-letter country code");
        }
        var allowed = new ArrayList<String>();
        for (var entry : read.value("SMS_ALLOWED_COUNTRIES", "").split(",")) {
            var code = entry.strip().toUpperCase(Locale.ROOT);
            if (code.isEmpty()) {
                continue;
            }
            if (COUNTRY.matcher(code).matches()) {
                allowed.add(code);
            } else {
                read.fail("SMS_ALLOWED_COUNTRIES", "holds an entry which is not a two-letter country code");
            }
        }
        switch (provider) {
            case "" -> { }
            case "mailpit" -> {
                if (production) {
                    read.fail("SMS_PROVIDER", "cannot be mailpit in production");
                }
            }
            case "twilio" -> {
                read.required("TWILIO_ACCOUNT_SID");
                read.required("TWILIO_AUTH_TOKEN");
                read.required("TWILIO_FROM");
            }
            case "webhook" -> {
                var uri = parse(read.required("SMS_WEBHOOK_URL"));
                if (uri == null || uri.getHost() == null || !isWeb(uri) || (production && !uri.getScheme().equals("https"))) {
                    read.fail("SMS_WEBHOOK_URL", "must be an address (https in production)");
                }
            }
            default -> read.fail("SMS_PROVIDER", "must be empty, mailpit, twilio or webhook");
        }
        return new Sms(provider, country, List.copyOf(allowed), read.value("TWILIO_ACCOUNT_SID", ""),
                read.value("TWILIO_AUTH_TOKEN", ""), read.value("TWILIO_FROM", ""), read.value("SMS_WEBHOOK_URL", ""),
                read.value("SMS_WEBHOOK_TOKEN", ""));
    }

    private static final Pattern PREFIX = Pattern.compile("([A-Za-z0-9._-]+/)+");

    private static Storage storage(Reader read, boolean production) {
        var driver = read.value("STORAGE_DRIVER", "local");
        if (!driver.equals("local") && !driver.equals("s3")) {
            read.fail("STORAGE_DRIVER", "must be local or s3");
        }
        S3 bucket = null;
        if (driver.equals("s3")) {
            var region = read.required("S3_REGION");
            var name = read.required("S3_BUCKET");
            var access = read.required("S3_ACCESS_KEY_ID");
            // Taken as it is: a space can be part of a secret.
            var secret = read.raw("S3_SECRET_ACCESS_KEY");
            if (secret.isEmpty()) {
                read.fail("S3_SECRET_ACCESS_KEY", "is required");
            }
            // Left out, the address of Amazon's service in the region.
            var endpoint = parse(read.value("S3_ENDPOINT", "https://s3." + region + ".amazonaws.com")
                    .replaceAll("/+$", ""));
            if (endpoint == null || endpoint.getHost() == null || !isWeb(endpoint) || !endpoint.getRawPath().isEmpty()
                    || endpoint.getRawUserInfo() != null || endpoint.getRawQuery() != null
                    || (production && !endpoint.getScheme().equals("https"))) {
                read.fail("S3_ENDPOINT", "must be an address such as https://s3.example.com (https in production)");
            }
            var style = read.value("S3_PATH_STYLE", "false");
            if (!style.equals("true") && !style.equals("false")) {
                read.fail("S3_PATH_STYLE", "must be true or false");
            }
            var prefix = read.value("S3_PREFIX", "");
            if (!prefix.isEmpty() && !PREFIX.matcher(prefix).matches()) {
                read.fail("S3_PREFIX", "must be folders such as production/, of letters, digits, \".\", \"_\" and \"-\"");
            }
            bucket = new S3(endpoint, region, name, access, secret, style.equals("true"), prefix);
        }
        return new Storage(read.value("STORAGE_PATH", "./data/uploads"), bucket);
    }

    /** Whether a Turnstile key is one of those Cloudflare publishes for tests. */
    private static boolean testKey(String key) {
        return key.length() > 20 && "123".indexOf(key.charAt(0)) >= 0
                && key.substring(1, 20).equals("x000000000000000000");
    }

    private static Turnstile turnstile(Reader read, boolean production) {
        if (!read.group("TURNSTILE_SITE_KEY", "TURNSTILE_SECRET_KEY")) {
            return null;
        }
        var widget = new Turnstile(read.value("TURNSTILE_SITE_KEY", ""), read.value("TURNSTILE_SECRET_KEY", ""),
                read.value("TURNSTILE_VERIFY_URL", ""));
        if (production && !widget.verifyUrl().isEmpty()) {
            // The secret is sent there, and its answer is believed.
            read.fail("TURNSTILE_VERIFY_URL", "must be left out in production");
        } else if (production && (testKey(widget.siteKey()) || testKey(widget.secretKey()))) {
            read.fail("TURNSTILE_SITE_KEY", "and TURNSTILE_SECRET_KEY must not be Cloudflare's test keys in production: "
                    + "they let everything pass or fail");
        }
        if (!widget.verifyUrl().isEmpty()) {
            var address = parse(widget.verifyUrl());
            if (address == null || address.getHost() == null || !isWeb(address)) {
                read.fail("TURNSTILE_VERIFY_URL", "must be an address");
            }
        }
        return widget;
    }

    private static final String RAZORPAY = "https://api.razorpay.com";

    private static Razorpay razorpay(Reader read, boolean production) {
        if (!read.group("RAZORPAY_KEY_ID", "RAZORPAY_KEY_SECRET", "RAZORPAY_WEBHOOK_SECRET")) {
            return null;
        }
        var recurring = read.value("RAZORPAY_RECURRING", "false");
        if (!recurring.equals("true") && !recurring.equals("false")) {
            read.fail("RAZORPAY_RECURRING", "must be true or false");
        }
        var url = read.value("RAZORPAY_API_URL", RAZORPAY).replaceAll("/+$", "");
        var address = parse(url);
        if (address == null || address.getHost() == null || !isWeb(address) || !address.getRawPath().isEmpty()
                || address.getRawUserInfo() != null || address.getRawQuery() != null) {
            read.fail("RAZORPAY_API_URL", "must be an address such as " + RAZORPAY);
        } else if (production && !url.equals(RAZORPAY)) {
            // The account's key is sent there.
            read.fail("RAZORPAY_API_URL", "must be left out in production");
        }
        return new Razorpay(read.value("RAZORPAY_KEY_ID", ""), read.value("RAZORPAY_KEY_SECRET", ""),
                read.value("RAZORPAY_WEBHOOK_SECRET", ""), url, recurring.equals("true"));
    }

    private static boolean webhooks(Reader read, boolean production) {
        var allow = read.value("WEBHOOKS_ALLOW_PRIVATE", "false");
        if (!allow.equals("true") && !allow.equals("false")) {
            read.fail("WEBHOOKS_ALLOW_PRIVATE", "must be true or false");
        } else if (allow.equals("true") && production) {
            read.fail("WEBHOOKS_ALLOW_PRIVATE",
                    "must not be true in production: team members could make the server call into your network");
        }
        return allow.equals("true");
    }

    private static Push push(Reader read, boolean production) {
        var allow = read.value("WEB_PUSH_ALLOW_PRIVATE", "false");
        if (!allow.equals("true") && !allow.equals("false")) {
            read.fail("WEB_PUSH_ALLOW_PRIVATE", "must be true or false");
        } else if (allow.equals("true") && production) {
            read.fail("WEB_PUSH_ALLOW_PRIVATE",
                    "must not be true in production: anyone signed in could make the server call into your network");
        }
        var private_ = read.value("WEB_PUSH_PRIVATE_KEY", "");
        if (private_.isEmpty()) {
            return null;
        }
        PushKeys.Pair keys = null;
        try {
            keys = PushKeys.parse(private_);
        } catch (GeneralSecurityException e) {
            read.fail("WEB_PUSH_PRIVATE_KEY", "must be a key made by the \"push-key\" command");
        }
        var subject = read.required("WEB_PUSH_SUBJECT");
        if (!subject.isEmpty() && !subject.startsWith("mailto:") && !subject.startsWith("https://")) {
            read.fail("WEB_PUSH_SUBJECT", "must be mailto:you@example.com or an https address");
        }
        return new Push(keys, subject, allow.equals("true"));
    }

    private static Providers providers(Reader read) {
        OAuthClient google = null;
        if (read.group("GOOGLE_CLIENT_ID", "GOOGLE_CLIENT_SECRET")) {
            google = new OAuthClient(read.value("GOOGLE_CLIENT_ID", ""), read.value("GOOGLE_CLIENT_SECRET", ""));
        }
        MicrosoftClient microsoft = null;
        if (read.group("MICROSOFT_CLIENT_ID", "MICROSOFT_CLIENT_SECRET")) {
            var tenant = read.value("MICROSOFT_TENANT", "common");
            if (!TENANT.matcher(tenant).matches()) {
                read.fail("MICROSOFT_TENANT", "must be common, organizations, consumers or a tenant id");
            }
            microsoft = new MicrosoftClient(read.value("MICROSOFT_CLIENT_ID", ""),
                    read.value("MICROSOFT_CLIENT_SECRET", ""), tenant);
        }
        AppleClient apple = null;
        if (read.group("APPLE_CLIENT_ID", "APPLE_TEAM_ID", "APPLE_KEY_ID", "APPLE_PRIVATE_KEY")) {
            var key = appleKey(read.value("APPLE_PRIVATE_KEY", ""));
            if (key == null) {
                read.fail("APPLE_PRIVATE_KEY", "must be the contents of Apple's .p8 file, as it is or in base64");
            }
            apple = new AppleClient(read.value("APPLE_CLIENT_ID", ""), read.value("APPLE_TEAM_ID", ""),
                    read.value("APPLE_KEY_ID", ""), key);
        }
        return new Providers(google, microsoft, apple);
    }

    /** The .p8 key. Variables hold one line poorly, so base64 of the file is accepted as well. */
    private static ECPrivateKey appleKey(String value) {
        var text = value.replace("\\n", "\n");
        try {
            var decoded = new String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8);
            if (decoded.contains("PRIVATE KEY")) {
                text = decoded;
            }
        } catch (IllegalArgumentException e) {
            // not base64: the file's own text
        }
        var body = text.replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
        try {
            var key = KeyFactory.getInstance("EC")
                    .generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(body)));
            return key instanceof ECPrivateKey ec && ec.getParams().getCurve().getField().getFieldSize() == 256 ? ec : null;
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            return null;
        }
    }

    /** What Spring Boot is told, from these settings. */
    public Map<String, Object> springProperties() {
        var properties = new LinkedHashMap<String, Object>();
        properties.put("server.port", http.port());
        if (!http.host().isEmpty()) {
            properties.put("server.address", http.host());
        }
        properties.put("spring.lifecycle.timeout-per-shutdown-phase", shutdownTimeout.toMillis() + "ms");
        properties.put("spring.datasource.url", database.jdbcUrl());
        properties.put("spring.datasource.username", database.user());
        properties.put("spring.datasource.password", database.password());
        properties.put("spring.data.redis.url", redisUrl);
        properties.put("logging.level.root", logLevel.toUpperCase());
        properties.put("management.server.port", metrics == null ? -1 : metrics.port());
        if (metrics != null && !metrics.host().isEmpty()) {
            properties.put("management.server.address", metrics.host());
        }
        properties.put("management.tracing.sampling.probability", traceRatio);
        properties.put("management.tracing.export.enabled", !traceEndpoint.isEmpty());
        if (!traceEndpoint.isEmpty()) {
            properties.put("management.opentelemetry.tracing.export.otlp.endpoint", traceEndpoint + "/v1/traces");
        }
        return properties;
    }

    private static Database database(Reader read) {
        var address = read.required("DATABASE_URL");
        if (address.isEmpty()) {
            return null;
        }
        var uri = parse(address);
        if (uri == null || uri.getHost() == null || uri.getRawPath().length() < 2
                || !(uri.getScheme().equals("postgres") || uri.getScheme().equals("postgresql"))) {
            read.fail("DATABASE_URL", "must be an address such as postgres://user:password@host:5432/name");
            return null;
        }
        var user = "";
        var password = "";
        if (uri.getRawUserInfo() != null) {
            var parts = uri.getRawUserInfo().split(":", 2);
            user = decode(parts[0]);
            password = parts.length > 1 ? decode(parts[1]) : "";
        }
        var jdbc = "jdbc:postgresql://" + uri.getHost() + (uri.getPort() < 0 ? "" : ":" + uri.getPort())
                + uri.getRawPath() + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
        return new Database(jdbc, user, password);
    }

    private static Listen listen(Reader read, String name, String value) {
        var colon = value.lastIndexOf(':');
        if (colon >= 0) {
            try {
                var port = Integer.parseInt(value.substring(colon + 1));
                // 0 asks for any free port, which the tests use.
                if (port >= 0 && port <= 65535) {
                    return new Listen(value.substring(0, colon).replaceAll("^\\[|\\]$", ""), port);
                }
            } catch (NumberFormatException e) {
                // said below
            }
        }
        read.fail(name, "must be an address to listen on, such as :8080");
        return null;
    }

    /** https://KEY@host[/path]/PROJECT, as such services give it. */
    private static ErrorService errorService(String dsn) {
        var uri = parse(dsn);
        if (uri == null || uri.getHost() == null || !isWeb(uri) || uri.getRawUserInfo() == null) {
            return null;
        }
        var key = uri.getRawUserInfo().split(":", 2)[0];
        var path = uri.getRawPath().replaceAll("/+$", "");
        var slash = path.lastIndexOf('/');
        if (key.isEmpty() || slash < 0 || slash == path.length() - 1) {
            return null;
        }
        var endpoint = uri.getScheme() + "://" + uri.getHost() + (uri.getPort() < 0 ? "" : ":" + uri.getPort())
                + path.substring(0, slash) + "/api/" + path.substring(slash + 1) + "/envelope/";
        return new ErrorService(URI.create(endpoint), key);
    }

    private static boolean isWeb(URI uri) {
        return "http".equals(uri.getScheme()) || "https".equals(uri.getScheme());
    }

    private static URI parse(String value) {
        try {
            var uri = new URI(value);
            return uri.getScheme() == null ? null : uri;
        } catch (URISyntaxException e) {
            return null; // the message would repeat the value
        }
    }

    private static String decode(String value) {
        return URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8);
    }

    private static final class Reader {
        private final Function<String, String> variable;
        private final List<String> problems = new ArrayList<>();

        Reader(Function<String, String> variable) {
            this.variable = variable;
        }

        String value(String name, String fallback) {
            var value = variable.apply(name);
            return value == null || value.isBlank() ? fallback : value.strip();
        }

        /** A value exactly as given, spaces and all. */
        String raw(String name) {
            var value = variable.apply(name);
            return value == null ? "" : value;
        }

        String required(String name) {
            var value = value(name, "");
            if (value.isEmpty()) {
                fail(name, "is required");
            }
            return value;
        }

        /** Whether any of a set of variables is given; if so, all of them must be. */
        boolean group(String... names) {
            if (Arrays.stream(names).allMatch(name -> value(name, "").isEmpty())) {
                return false;
            }
            for (var name : names) {
                required(name);
            }
            return true;
        }

        void fail(String name, String why) {
            problems.add(name + " " + why);
        }
    }
}
