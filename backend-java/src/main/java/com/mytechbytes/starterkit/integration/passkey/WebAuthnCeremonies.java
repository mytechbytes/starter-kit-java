package com.mytechbytes.starterkit.integration.passkey;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import com.webauthn4j.WebAuthnManager;
import com.webauthn4j.converter.AttestedCredentialDataConverter;
import com.webauthn4j.converter.util.ObjectConverter;
import com.webauthn4j.credential.CredentialRecordImpl;
import com.webauthn4j.data.AuthenticationData;
import com.webauthn4j.data.AuthenticationParameters;
import com.webauthn4j.data.PublicKeyCredentialParameters;
import com.webauthn4j.data.PublicKeyCredentialType;
import com.webauthn4j.data.RegistrationParameters;
import com.webauthn4j.data.attestation.statement.COSEAlgorithmIdentifier;
import com.webauthn4j.data.attestation.statement.NoneAttestationStatement;
import com.webauthn4j.data.client.Origin;
import com.webauthn4j.data.client.challenge.DefaultChallenge;
import com.webauthn4j.server.ServerProperty;
import com.webauthn4j.verifier.exception.MaliciousCounterValueException;
import tools.jackson.databind.json.JsonMapper;

/** Passkeys checked by WebAuthn4J. Which make of device it is does not matter here, so it is not asked. */
public class WebAuthnCeremonies implements PasskeyCeremonies {

    /** How long a person has to answer. */
    public static final Duration LIFETIME = Duration.ofMinutes(5);
    private static final Base64.Encoder TEXT = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder BYTES = Base64.getUrlDecoder();
    /** Ed25519, ECDSA with SHA-256 and RSA with SHA-256: what devices make. */
    private static final List<Integer> ALGORITHMS = List.of(-7, -8, -257);

    /** What a question keeps: its challenge, and the passkeys it asked for, if it named any. */
    private record State(String challenge, List<String> allowed) {
    }

    /** What is kept of a passkey. All of it is public: the secret never leaves the person's device. */
    private record Kept(String key, long counter, boolean backupEligible) {
    }

    private final String host;
    private final Origin origin;
    private final JsonMapper json;
    private final ObjectConverter converter = new ObjectConverter();
    private final AttestedCredentialDataConverter keys = new AttestedCredentialDataConverter(converter);
    private final WebAuthnManager manager = WebAuthnManager.createNonStrictWebAuthnManager(converter);
    private final SecureRandom random = new SecureRandom();

    public WebAuthnCeremonies(String host, String origin, JsonMapper json) {
        this.host = host;
        this.origin = new Origin(origin);
        this.json = json;
    }

    @Override
    public boolean available() {
        return true;
    }

    private String challenge() {
        var bytes = new byte[32];
        random.nextBytes(bytes);
        return TEXT.encodeToString(bytes);
    }

    private ServerProperty server(State state) {
        return ServerProperty.builder().origin(origin).rpId(host)
                .challenge(new DefaultChallenge(BYTES.decode(state.challenge()))).build();
    }

    private static Map<String, Object> descriptor(byte[] id) {
        return Map.of("type", "public-key", "id", TEXT.encodeToString(id));
    }

    private Question question(Map<String, Object> options, State state) {
        return new Question(Map.of("publicKey", options), json.writeValueAsString(state));
    }

    @Override
    public Question register(Person person) {
        var state = new State(challenge(), List.of());
        var options = new LinkedHashMap<String, Object>();
        options.put("rp", Map.of("id", host, "name", host));
        options.put("user", Map.of("id", TEXT.encodeToString(person.handle()), "name", person.name(),
                "displayName", person.displayName()));
        options.put("challenge", state.challenge());
        options.put("pubKeyCredParams",
                ALGORITHMS.stream().map(alg -> Map.of("type", "public-key", "alg", alg)).toList());
        options.put("timeout", LIFETIME.toMillis());
        options.put("excludeCredentials", person.credentials().stream().map(c -> descriptor(c.id())).toList());
        // Kept on the device with who it is for, so that signing in needs no address typed.
        options.put("authenticatorSelection", Map.of("residentKey", "required", "requireResidentKey", true,
                "userVerification", "required"));
        options.put("attestation", "none");
        return question(options, state);
    }

    @Override
    public Credential registered(String state, String answer) throws Rejected {
        var kept = json.readValue(state, State.class);
        var wanted = ALGORITHMS.stream().map(alg -> new PublicKeyCredentialParameters(
                PublicKeyCredentialType.PUBLIC_KEY, COSEAlgorithmIdentifier.create(alg))).toList();
        try {
            var data = manager.parseRegistrationResponseJSON(answer);
            manager.verify(data, new RegistrationParameters(server(kept), wanted, true, true));
            var device = data.getAttestationObject().getAuthenticatorData();
            var attested = device.getAttestedCredentialData();
            var stored = new Kept(TEXT.encodeToString(keys.convert(attested)), device.getSignCount(),
                    device.isFlagBE());
            return new Credential(attested.getCredentialId(), json.writeValueAsString(stored), device.isFlagBS());
        } catch (RuntimeException e) {
            // The library throws its own faults for whatever does not hold, and for what cannot be read.
            throw new Rejected(e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    @Override
    public Question signIn() {
        var state = new State(challenge(), List.of());
        var options = new LinkedHashMap<String, Object>();
        options.put("challenge", state.challenge());
        options.put("timeout", LIFETIME.toMillis());
        options.put("rpId", host);
        options.put("userVerification", "required");
        return question(options, state);
    }

    @Override
    public Question confirm(Person person) {
        var allowed = new ArrayList<String>();
        person.credentials().forEach(c -> allowed.add(TEXT.encodeToString(c.id())));
        var state = new State(challenge(), allowed);
        var options = new LinkedHashMap<String, Object>();
        options.put("challenge", state.challenge());
        options.put("timeout", LIFETIME.toMillis());
        options.put("rpId", host);
        options.put("allowCredentials", person.credentials().stream().map(c -> descriptor(c.id())).toList());
        options.put("userVerification", "required");
        return question(options, state);
    }

    private AuthenticationData parse(String answer) throws Rejected {
        try {
            return manager.parseAuthenticationResponseJSON(answer);
        } catch (RuntimeException e) {
            throw new Rejected("the answer cannot be read: " + e.getClass().getSimpleName());
        }
    }

    private Credential check(Person person, State state, AuthenticationData data) throws Rejected, Copied {
        var held = person.credentials().stream()
                .filter(c -> MessageDigest.isEqual(c.id(), data.getCredentialId())).findFirst()
                .orElseThrow(() -> new Rejected("the account has no such passkey"));
        var handle = data.getUserHandle();
        if (handle != null && handle.length > 0 && !MessageDigest.isEqual(handle, person.handle())) {
            throw new Rejected("the passkey is somebody else's");
        }
        var kept = json.readValue(held.data(), Kept.class);
        try {
            var device = data.getAuthenticatorData();
            var record = new CredentialRecordImpl(new NoneAttestationStatement(), true, kept.backupEligible(),
                    held.synced(), kept.counter(), keys.convert(BYTES.decode(kept.key())), null, null, null, null);
            List<byte[]> allowed = state.allowed().isEmpty() ? null
                    : state.allowed().stream().map(BYTES::decode).toList();
            manager.verify(data, new AuthenticationParameters(server(state), record, allowed, true, true));
            var next = new Kept(kept.key(), device.getSignCount(), kept.backupEligible());
            return new Credential(held.id(), json.writeValueAsString(next), device.isFlagBS());
        } catch (MaliciousCounterValueException e) {
            throw new Copied();
        } catch (RuntimeException e) {
            throw new Rejected(e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    @Override
    public Credential signedIn(String state, String answer, Function<byte[], Person> find) throws Rejected, Copied {
        var data = parse(answer);
        var handle = data.getUserHandle();
        if (handle == null || handle.length == 0) {
            throw new Rejected("the answer does not say whose the passkey is");
        }
        var person = find.apply(handle);
        if (person == null) {
            throw new Rejected("there is no such account");
        }
        return check(person, json.readValue(state, State.class), data);
    }

    @Override
    public Credential confirmed(Person person, String state, String answer) throws Rejected, Copied {
        return check(person, json.readValue(state, State.class), parse(answer));
    }
}
