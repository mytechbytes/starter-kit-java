package com.mytechbytes.starterkit.translations.service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.mytechbytes.starterkit.admin.service.PlatformSettings;
import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.changes.ChangeNotices;
import com.mytechbytes.starterkit.common.changes.Held;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.id.Rows;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.common.text.Text;
import com.mytechbytes.starterkit.common.text.Translator;
import com.mytechbytes.starterkit.translations.dto.Views;
import com.mytechbytes.starterkit.translations.entity.LanguageEntity;
import com.mytechbytes.starterkit.translations.entity.Translation;
import com.mytechbytes.starterkit.translations.repository.LanguageRepository;
import com.mytechbytes.starterkit.translations.repository.TranslationRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The languages the application is offered in and the wording in each: what ships with the program, and what
 * administrators change or add. It serves the wording to the web screens and to a mobile application.
 */
@Service
public class Translations {

    private static final String WEB = "web";
    private static final String MOBILE = "mobile";
    private static final String SERVER = "server";
    private static final List<String> PLATFORMS = List.of(WEB, MOBILE, SERVER);
    private static final int MAX_KEY = 600;
    private static final int MAX_VALUE = 2000;
    private static final int MAX_IMPORT = 3000;
    private static final Pattern CODE = Pattern.compile("[a-z]{2,3}(-[A-Z]{2})?");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{[A-Za-z][A-Za-z0-9]*\\}");
    private static final String TOPIC = "translations";

    private final LanguageRepository languages;
    private final TranslationRepository translations;
    private final Shipped shipped;
    private final PlatformSettings platform;
    private final AuditRecorder audit;
    private final ChangeNotices notices;
    private final TransactionTemplate transaction;
    private final Clock clock;
    /** The server's changed sentences by language, and the codes offered: each held for a short while. */
    private final Map<String, Held<Map<String, String>>> sentences = new ConcurrentHashMap<>();
    private final Held<List<String>> codes;

    Translations(LanguageRepository languages, TranslationRepository translations, Shipped shipped,
            PlatformSettings platform, AuditRecorder audit, ChangeNotices notices, TransactionTemplate transaction,
            Clock clock) {
        this.languages = languages;
        this.translations = translations;
        this.shipped = shipped;
        this.platform = platform;
        this.audit = audit;
        this.notices = notices;
        this.transaction = transaction;
        this.clock = clock;
        this.codes = new Held<>(() -> languages.all().stream().filter(LanguageEntity::enabled)
                .map(LanguageEntity::code).toList(), clock);
        notices.on(TOPIC, this::forget);
    }

    private static ApiException problem(String field, Message message) {
        return ApiException.invalid(Map.of(field, message), message);
    }

    private static ApiException conflict(Message message) {
        return ApiException.of(ErrorCode.CONFLICT, message);
    }

    private LanguageEntity language(String code) {
        return languages.findById(code == null ? "" : code).orElseThrow(ApiException::notFound);
    }

    /** The languages people may choose, and the one new accounts get. */
    public Views.OfferedLanguages offered() {
        return new Views.OfferedLanguages(languages.all().stream().filter(LanguageEntity::enabled)
                .map(l -> new Views.Offered(l.code(), l.name(), l.nativeName())).toList(), platform.language());
    }

    /** Whether there is such a language, offered or not. */
    public boolean known(String code) {
        return languages.findById(code == null ? "" : code).isPresent();
    }

    private Map<String, Translation> changed(String platform, String language) {
        return translations.of(platform, language).stream()
                .collect(Collectors.toMap(Translation::key, t -> t));
    }

    /** What one platform has to say in one language: shipped wording with changes over it. */
    private Map<String, String> layer(String platform, String language) {
        var out = new TreeMap<>(shipped.of(platform, language));
        translations.of(platform, language).forEach(t -> out.put(t.key(), t.value()));
        return out;
    }

    /**
     * The wording a program shows in a language: the English, with the language's own over it. The web and mobile
     * programs also get the server's, as the server answers with words of its own. A language not offered is not found.
     */
    public Views.Messages messages(String platform, String language) {
        if (!WEB.equals(platform) && !MOBILE.equals(platform)) {
            throw ApiException.notFound();
        }
        if (!language(language).enabled()) {
            throw ApiException.notFound();
        }
        var out = new TreeMap<String, String>();
        for (var tongue : language.equals(Translator.SOURCE) ? List.of(language)
                : List.of(Translator.SOURCE, language)) {
            for (var from : List.of(SERVER, platform)) {
                out.putAll(layer(from, tongue));
            }
        }
        return new Views.Messages(platform, language, out);
    }

    private static void knownPlatform(String platform) {
        if (platform == null || !PLATFORMS.contains(platform)) {
            throw problem("platform", Message.CHOOSE_PLATFORM);
        }
    }

    /**
     * A key's wording in a language as it comes with the program, if it does. In the source language a key without a
     * file entry is its own wording.
     */
    private Optional<String> comesWith(String platform, String language, String key, java.util.Set<String> known) {
        var value = shipped.of(platform, language).get(key);
        if (value != null) {
            return Optional.of(value);
        }
        return language.equals(Translator.SOURCE) && !platform.equals(MOBILE) && known.contains(key)
                ? Optional.of(key)
                : Optional.empty();
    }

    /** Every key of a platform in a language, in order. */
    public List<Views.Row> rows(String platform, String language) {
        knownPlatform(platform);
        language(language);
        var known = shipped.keys(platform);
        var all = new TreeSet<>(known);
        all.addAll(translations.keys(platform));
        var changes = changed(platform, language);
        var english = language.equals(Translator.SOURCE) ? changes : changed(platform, Translator.SOURCE);
        var rows = new ArrayList<Views.Row>(all.size());
        for (var key : all) {
            var said = english.containsKey(key) ? english.get(key).value()
                    : comesWith(platform, Translator.SOURCE, key, known).orElse(key);
            var own = comesWith(platform, language, key, known).orElse("");
            var change = changes.get(key);
            var state = change != null ? known.contains(key) && !own.isEmpty() ? "changed" : "added"
                    : own.isEmpty() ? "missing" : "shipped";
            rows.add(new Views.Row(key, said, change == null ? own : change.value(), own, state,
                    change == null ? null : change.updatedAt()));
        }
        return rows;
    }

    /** Every language with how much of each platform's wording it has. */
    public List<Views.Language> administered() {
        return languages.all().stream().map(l -> new Views.Language(l.code(), l.name(), l.nativeName(), l.enabled(),
                PLATFORMS.stream().map(p -> {
                    var rows = rows(p, l.code());
                    var done = (int) rows.stream().filter(row -> !row.state().equals("missing")).count();
                    return new Views.Progress(p, done, rows.size());
                }).toList())).toList();
    }

    private record Names(String name, String nativeName, Map<String, Text> problems) {
    }

    private static Names names(String name, String nativeName) {
        var problems = new LinkedHashMap<String, Text>();
        var first = name == null ? "" : name.strip();
        var second = nativeName == null ? "" : nativeName.strip();
        for (var given : List.of(Map.entry("name", first), Map.entry("nativeName", second))) {
            var length = given.getValue().codePointCount(0, given.getValue().length());
            if (length == 0 || length > 60) {
                problems.put(given.getKey(), Text.of(Message.MAX_60_NAME));
            }
        }
        return new Names(first, second, problems);
    }

    /** Runs a change, and has the wording read afresh afterwards, here and everywhere. */
    private void change(Runnable work) {
        try {
            transaction.executeWithoutResult(status -> work.run());
        } finally {
            notices.say(TOPIC);
            forget();
        }
    }

    private void record(String action, Map<String, Object> metadata) {
        audit.record(new AuditEntry(AuditEntry.Category.ADMIN, action, "translation", null, null, metadata));
    }

    /** Adds a language, switched off until its wording is ready. */
    public void addLanguage(String code, String name, String nativeName) {
        var given = names(name, nativeName);
        var chosen = code == null ? "" : code.strip();
        if (!CODE.matcher(chosen).matches()) {
            given.problems().put("code", Text.of(Message.LANGUAGE_CODE));
        }
        if (!given.problems().isEmpty()) {
            throw ApiException.invalidInputs(given.problems());
        }
        try {
            change(() -> {
                if (languages.findById(chosen).isPresent()) {
                    throw problem("code", Message.LANGUAGE_EXISTS);
                }
                languages.saveAndFlush(new LanguageEntity(chosen, given.name(), given.nativeName()));
                record("language.added", Map.of("language", chosen));
            });
        } catch (DataIntegrityViolationException e) {
            if (Rows.brokenRule(e).orElse("").equals("languages_pkey")) {
                throw problem("code", Message.LANGUAGE_EXISTS);
            }
            throw e;
        }
    }

    /** Renames a language, or offers it or stops offering it. */
    public void changeLanguage(String code, String name, String nativeName, boolean enabled) {
        var given = names(name, nativeName);
        if (!given.problems().isEmpty()) {
            throw ApiException.invalidInputs(given.problems());
        }
        if (!enabled && Translator.SOURCE.equals(code)) {
            throw conflict(Message.ENGLISH_STAYS);
        }
        if (!enabled && platform.language().equals(code)) {
            throw conflict(Message.DEFAULT_LANGUAGE_STAYS);
        }
        change(() -> {
            language(code).change(given.name(), given.nativeName(), enabled);
            record("language.changed", Map.of("language", code, "enabled", enabled));
        });
    }

    /** The names filled into a text, such as {name}. */
    private static TreeSet<String> placeholders(String text) {
        return PLACEHOLDER.matcher(text).results().map(found -> found.group())
                .collect(Collectors.toCollection(TreeSet::new));
    }

    /** What is wrong with wording for a key whose English is given, if anything. */
    private static Optional<Text> check(String english, String value) {
        if (value.isEmpty()) {
            return Optional.of(Text.of(Message.ENTER_WORDING));
        }
        if (value.codePointCount(0, value.length()) > MAX_VALUE) {
            return Optional.of(Text.of(Message.WORDING_TOO_LONG));
        }
        var wanted = placeholders(english);
        if (!wanted.equals(placeholders(value))) {
            return Optional.of(wanted.isEmpty() ? Text.of(Message.NOTHING_TO_FILL_IN)
                    : Text.of(Message.KEEP_THE_NAMES, Map.of("value1", String.join(" ", wanted))));
        }
        return Optional.empty();
    }

    private record Written(String key, String value) {
    }

    private record Checked(List<Written> entries, TreeMap<String, Text> problems) {
    }

    /**
     * Checks every entry. Only a mobile application's wording may bring keys of its own: the web screens and the server
     * ask for theirs alone.
     */
    private Checked checkAll(String platform, String language, Map<String, String> messages) {
        var english = new LinkedHashMap<String, String>();
        rows(platform, language).forEach(row -> english.put(row.key(), row.english()));
        var built = shipped.keys(platform);
        var problems = new TreeMap<String, Text>();
        var entries = new ArrayList<Written>();
        new TreeMap<>(messages).forEach((key, given) -> {
            var value = given == null ? "" : given.strip();
            var source = english.get(key);
            if (source == null) {
                if (!platform.equals(MOBILE)) {
                    problems.put(key, Text.of(Message.NO_SUCH_TEXT));
                    return;
                }
                if (!key.strip().equals(key) || key.isEmpty() || key.codePointCount(0, key.length()) > MAX_KEY) {
                    problems.put(key, Text.of(Message.KEY_LENGTH));
                    return;
                }
                // A new key says in English what it is first given.
                source = value;
            }
            // The English may change what it fills in only as far as the program provides: the shipped text decides.
            var comes = comesWith(platform, Translator.SOURCE, key, built);
            if (comes.isPresent()) {
                source = comes.get();
            } else if (language.equals(Translator.SOURCE)) {
                source = value;
            }
            var wrong = check(source, value);
            if (wrong.isPresent()) {
                problems.put(key, wrong.get());
            } else {
                entries.add(new Written(key, value));
            }
        });
        return new Checked(entries, problems);
    }

    private void store(String platform, String language, List<Written> entries) {
        UUID by = Principal.current().map(Principal::userId).orElse(null);
        change(() -> {
            for (var entry : entries) {
                var name = new Translation.Name(platform, language, entry.key());
                translations.findById(name).ifPresentOrElse(
                        found -> found.write(entry.value(), by, clock.instant()),
                        () -> translations.save(new Translation(platform, language, entry.key(), entry.value(), by,
                                clock.instant())));
            }
            var metadata = new LinkedHashMap<String, Object>(
                    Map.of("platform", platform, "language", language, "count", entries.size()));
            if (entries.size() == 1) {
                metadata.put("key", entries.getFirst().key());
            }
            record("translation.changed", metadata);
        });
    }

    /** Writes wording for one key. */
    public void set(String platform, String language, String key, String value) {
        var single = new LinkedHashMap<String, String>();
        single.put(key == null ? "" : key, value);
        var checked = checkAll(platform, language, single);
        if (!checked.problems().isEmpty()) {
            throw ApiException.invalidInputs(Map.of("value", checked.problems().firstEntry().getValue()));
        }
        store(platform, language, checked.entries());
    }

    /** Writes wording for many keys: all of them, or none if any is wrong. It returns how many. */
    public int importAll(String platform, String language, Map<String, String> messages) {
        if (messages == null || messages.isEmpty() || messages.size() > MAX_IMPORT) {
            throw problem("messages", Message.IMPORT_SIZE);
        }
        var checked = checkAll(platform, language, messages);
        if (!checked.problems().isEmpty()) {
            var first = checked.problems().firstEntry();
            // What is wrong with the first one stands inside the sentence, in the reader's language.
            var wrong = first.getValue();
            var values = new LinkedHashMap<String, Object>(wrong.values());
            values.put("key", first.getKey());
            values.put("value2", wrong.message());
            throw ApiException.field("messages", Message.NOTHING_IMPORTED, values);
        }
        store(platform, language, checked.entries());
        return checked.entries().size();
    }

    /**
     * Removes a change, so that the shipped wording shows again. With no language it removes a key that was added, in
     * every language.
     */
    public void reset(String platform, String language, String key) {
        knownPlatform(platform);
        var everywhere = language == null || language.isEmpty();
        var name = key == null ? "" : key;
        if (everywhere && shipped.keys(platform).contains(name)) {
            throw conflict(Message.COMES_WITH_THE_PROGRAM);
        }
        change(() -> {
            var found = everywhere ? translations.deleteKey(platform, name)
                    : translations.delete(platform, language, name);
            if (found > 0) {
                record("translation.reset", Map.of("platform", platform, "language",
                        everywhere ? "" : language, "key", name));
            }
        });
    }

    private void forget() {
        sentences.clear();
        codes.forget();
    }

    /** The server's sentences as administrators worded them in a language, held for a short while. */
    Map<String, String> serverChanges(String language) {
        return sentences.computeIfAbsent(language, code -> new Held<>(
                () -> translations.of(SERVER, code).stream()
                        .collect(Collectors.toMap(Translation::key, Translation::value)),
                clock)).get();
    }

    List<String> offeredCodes() {
        return codes.get();
    }
}
