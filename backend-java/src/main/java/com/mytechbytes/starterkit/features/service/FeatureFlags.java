package com.mytechbytes.starterkit.features.service;

import com.mytechbytes.starterkit.common.modules.InstalledModule;
import java.util.stream.Stream;
import java.util.Comparator;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.changes.ChangeNotices;
import com.mytechbytes.starterkit.common.changes.Held;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.list.NativePage;
import com.mytechbytes.starterkit.common.list.Search;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.common.text.Text;
import com.mytechbytes.starterkit.features.dto.Choice;
import com.mytechbytes.starterkit.features.dto.Flag;
import com.mytechbytes.starterkit.features.dto.FlagChange;
import com.mytechbytes.starterkit.features.entity.FeatureFlag;
import com.mytechbytes.starterkit.features.repository.FeatureFlagRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Which parts of the application are switched on. Some features are built into the program, which checks them itself; an
 * administrator may add further flags for new code, or an application elsewhere, to ask about.
 */
@Service
public class FeatureFlags {

    public static final String TEAM_CREATION = "team_creation";
    public static final String SOCIAL_SIGN_IN = "social_sign_in";
    public static final String MOBILE_SIGN_IN = "mobile_sign_in";
    public static final String PASSKEY_SIGN_IN = "passkey_sign_in";

    /** A feature built into the program. It is on until someone switches it off. */
    private record Definition(String key, String name, String description) {
    }

    /** The core's, in the order screens show them; each module adds its own. */
    private static final List<Definition> CORE = List.of(
            new Definition(TEAM_CREATION, "Creating teams",
                    "People making teams of their own. Teams that exist, and personal teams, stay as they are."),
            new Definition(SOCIAL_SIGN_IN, "Sign-in with Google, Microsoft and Apple",
                    "Anyone who signs in no other way cannot sign in while it is off."),
            new Definition(MOBILE_SIGN_IN, "Sign-in with a mobile number",
                    "Anyone who signs in no other way cannot sign in while it is off."),
            new Definition(PASSKEY_SIGN_IN, "Sign-in with passkeys",
                    "Anyone who signs in no other way cannot sign in while it is off."));

    /** How many flags may be added, and how many teams or plans one can name. */
    private static final int MOST_ADDED = 200;
    private static final int MOST_TARGETS = 100;
    private static final Pattern KEY = Pattern.compile("[a-z][a-z0-9_.-]{1,59}");
    private static final String TOPIC = "features";

    private final FeatureFlagRepository flags;
    private final TeamPlans plans;
    private final AuditRecorder audit;
    private final ChangeNotices notices;
    private final TransactionTemplate transaction;
    private final Held<List<Flag>> held;
    /** Every feature built into the program. */
    private final List<Definition> builtIn;

    FeatureFlags(FeatureFlagRepository flags, TeamPlans plans, AuditRecorder audit, ChangeNotices notices,
            TransactionTemplate transaction, Clock clock, List<InstalledModule> modules) {
        this.builtIn = Stream.concat(CORE.stream(), modules.stream()
                .sorted(Comparator.comparing(InstalledModule::name))
                .flatMap(module -> module.features().stream())
                .map(feature -> new Definition(feature.key(), feature.name(), feature.description()))).toList();
        this.flags = flags;
        this.plans = plans;
        this.audit = audit;
        this.notices = notices;
        this.transaction = transaction;
        this.held = new Held<>(this::merged, clock);
        notices.on(TOPIC, held::forget);
    }

    private Optional<Definition> definition(String key) {
        return builtIn.stream().filter(d -> d.key().equals(key)).findFirst();
    }

    private static List<UUID> ids(Object text) {
        var value = (String) text;
        return value == null || value.isEmpty() ? List.of()
                : Arrays.stream(value.split(",")).map(UUID::fromString).toList();
    }

    /** Every flag: the built-in ones as stored or as the program says, then those added, in order of their keys. */
    private List<Flag> merged() {
        var stored = new LinkedHashMap<String, Object[]>();
        flags.rows().forEach(row -> stored.put((String) row[0], row));
        var out = new ArrayList<Flag>();
        for (var d : builtIn) {
            var row = stored.get(d.key());
            out.add(new Flag(d.key(), d.name(), d.description(), row == null || (Boolean) row[3], true,
                    row == null ? null : NativePage.moment(row[4]), row == null ? "" : (String) row[5], false,
                    List.of(), List.of(), 0));
        }
        stored.forEach((key, row) -> {
            // A row left by a built-in feature since removed from the program has no name, and is no flag.
            if (definition(key).isEmpty() && !((String) row[1]).isEmpty()) {
                out.add(new Flag(key, (String) row[1], (String) row[2], (Boolean) row[3], false,
                        NativePage.moment(row[4]), (String) row[5], (Boolean) row[6], ids(row[7]), ids(row[8]),
                        ((Number) row[9]).intValue()));
            }
        });
        return List.copyOf(out);
    }

    /** Every flag. */
    public List<Flag> all() {
        return held.get();
    }

    private Optional<Flag> find(String key) {
        return all().stream().filter(flag -> flag.key().equals(key)).findFirst();
    }

    /**
     * Whether a feature is on for everyone. One nobody has heard of is off, and so, asked this way, is one that is only
     * for some teams.
     */
    public boolean enabled(String key) {
        return find(key).filter(flag -> flag.enabled() && !flag.targeted()).isPresent();
    }

    /** Refuses what is switched off. */
    public void require(String key) {
        if (!enabled(key)) {
            throw off();
        }
    }

    public static ApiException off() {
        return ApiException.of(ErrorCode.FEATURE_DISABLED, Message.SWITCHED_OFF);
    }

    /** Places a team, for one flag, from 0 to 99. Each flag has its own order, so the same teams are not always first. */
    static int bucket(String key, UUID teamId) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update(key.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update(java.nio.ByteBuffer.allocate(16).putLong(teamId.getMostSignificantBits())
                    .putLong(teamId.getLeastSignificantBits()).array());
            var first = java.nio.ByteBuffer.wrap(digest.digest(), 0, 4).getInt();
            return (int) (Integer.toUnsignedLong(first) % 100);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private boolean includes(Flag flag, UUID teamId) {
        if (!flag.enabled()) {
            return false;
        }
        if (!flag.targeted() || flag.teamIds().contains(teamId) || bucket(flag.key(), teamId) < flag.percent()) {
            return true;
        }
        return !flag.planIds().isEmpty() && plans.planOf(teamId).filter(flag.planIds()::contains).isPresent();
    }

    /** Whether a feature is on for a team. */
    public boolean enabledFor(String key, UUID teamId) {
        return find(key).filter(flag -> includes(flag, teamId)).isPresent();
    }

    /** Every feature, and whether it is on for everyone: what someone who names no team is told. */
    public Map<String, Boolean> states() {
        var out = new LinkedHashMap<String, Boolean>();
        all().forEach(flag -> out.put(flag.key(), flag.enabled() && !flag.targeted()));
        return out;
    }

    /** Every feature, and whether it is on for a team. */
    public Map<String, Boolean> forTeam(UUID teamId) {
        var out = new LinkedHashMap<String, Boolean>();
        all().forEach(flag -> out.put(flag.key(), includes(flag, teamId)));
        return out;
    }

    /** The plans, and the teams whose names hold the words, that a flag can name. */
    public Map<String, List<Choice>> choices(String words) {
        var teams = flags.teams(Search.like(Search.of(words))).stream()
                .map(row -> new Choice((UUID) row[0], (String) row[1])).toList();
        return Map.of("plans", plans.plans(), "teams", teams);
    }

    private static ApiException problem(String field, Message message) {
        return ApiException.invalid(Map.of(field, message), message);
    }

    private static ApiException conflict(Message message) {
        return ApiException.of(ErrorCode.CONFLICT, message);
    }

    private record Words(String name, String description) {
    }

    private static Words words(String name, String description, Map<String, Text> problems) {
        var given = name == null ? "" : name.strip();
        var about = description == null ? "" : description.strip();
        var length = given.codePointCount(0, given.length());
        if (length == 0 || length > 80) {
            problems.put("name", Text.of(Message.MAX_80_NAME));
        }
        if (about.codePointCount(0, about.length()) > 300) {
            problems.put("description", Text.of(Message.AT_MOST, Map.of("most", 300)));
        }
        return new Words(given, about);
    }

    /** Runs a change to the flags, one at a time, and has them read afresh afterwards, here and everywhere. */
    private void change(Consumer<UUID> work) {
        var by = Principal.current().orElseThrow(ApiException::unauthorized).userId();
        try {
            transaction.executeWithoutResult(status -> {
                flags.lock();
                // What is held may be older than the lock.
                held.forget();
                work.accept(by);
            });
        } finally {
            held.forget();
            notices.say(TOPIC);
        }
    }

    private void record(String action, String key) {
        audit.record(new AuditEntry(AuditEntry.Category.ADMIN, action, "feature_flag", null, null,
                Map.of("feature", key)));
    }

    /** Makes a new flag, switched off. */
    public void add(String key, String name, String description) {
        var given = key == null ? "" : key.strip();
        var problems = new LinkedHashMap<String, Text>();
        var words = words(name, description, problems);
        if (!KEY.matcher(given).matches()) {
            problems.put("key", Text.of(Message.FEATURE_KEY));
        }
        if (!problems.isEmpty()) {
            throw ApiException.invalidInputs(problems);
        }
        change(by -> {
            if (definition(given).isPresent() || flags.findById(given).isPresent()) {
                throw problem("key", Message.FEATURE_KEY_TAKEN);
            }
            if (all().size() - builtIn.size() >= MOST_ADDED) {
                throw conflict(Message.TOO_MANY_FLAGS);
            }
            var flag = new FeatureFlag(given, false);
            flag.set(words.name(), words.description(), false, by);
            try {
                flags.saveAndFlush(flag);
            } catch (DataIntegrityViolationException e) {
                throw problem("key", Message.FEATURE_KEY_TAKEN);
            }
            record("feature.added", given);
        });
    }

    private static List<UUID> distinct(List<UUID> ids) {
        return ids == null ? List.of() : ids.stream().filter(java.util.Objects::nonNull).distinct().toList();
    }

    private static FlagChange.Audience checked(FlagChange.Audience asked) {
        var plans = distinct(asked.planIds());
        var teams = distinct(asked.teamIds());
        if (plans.size() > MOST_TARGETS || teams.size() > MOST_TARGETS) {
            throw problem("audience", Message.TOO_MANY_TARGETS);
        }
        if (asked.percent() < 0 || asked.percent() > 100) {
            throw problem("audience.percent", Message.PERCENT_RANGE);
        }
        return asked.targeted() ? new FlagChange.Audience(true, plans, teams, asked.percent())
                : new FlagChange.Audience(false, List.of(), List.of(), 0);
    }

    /** Switches a flag, or renames or aims one that was added. */
    public void update(String key, FlagChange change) {
        change(by -> {
            var flag = find(key).orElseThrow(ApiException::notFound);
            if (flag.builtIn() && change.audience() != null && change.audience().targeted()) {
                throw problem("audience", Message.BUILT_IN_FOR_ALL);
            }
            var was = new FlagChange.Audience(flag.targeted(), flag.planIds(), flag.teamIds(), flag.percent());
            var audience = change.audience() == null ? was : checked(change.audience());
            var problems = new LinkedHashMap<String, Text>();
            var words = words(change.name() == null ? flag.name() : change.name(),
                    change.description() == null ? flag.description() : change.description(), problems);
            if (!flag.builtIn() && !problems.isEmpty()) {
                throw ApiException.invalidInputs(problems);
            }
            var renamed = !words.name().equals(flag.name()) || !words.description().equals(flag.description());
            if (flag.builtIn() && renamed) {
                throw problem("name", Message.BUILT_IN_KEEPS_NAME);
            }
            var enabled = change.enabled() == null ? flag.enabled() : change.enabled();
            var switched = enabled != flag.enabled();
            var aimed = !audience.equals(was);
            if (!switched && !renamed && !aimed) {
                return;
            }
            var row = flags.findById(key).orElseGet(() -> new FeatureFlag(key, enabled));
            row.set(flag.builtIn() ? "" : words.name(), flag.builtIn() ? "" : words.description(), enabled, by);
            row.aim(audience.targeted(), audience.planIds().toArray(UUID[]::new),
                    audience.teamIds().toArray(UUID[]::new), audience.percent());
            flags.saveAndFlush(row);
            if (renamed || aimed) {
                record("feature.changed", key);
            }
            if (switched) {
                record(enabled ? "feature.switched_on" : "feature.switched_off", key);
            }
        });
    }

    /** Deletes a flag that was added. Code that asks about it afterwards is told it is off. */
    public void remove(String key) {
        change(by -> {
            if (definition(key).isPresent()) {
                throw conflict(Message.BUILT_IN_STAYS);
            }
            var row = flags.findById(key).orElseThrow(ApiException::notFound);
            flags.delete(row);
            record("feature.removed", key);
        });
    }
}
