package com.mytechbytes.starterkit.common.text;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Puts the server's sentences into a person's language: as administrators worded them, otherwise from the wording that
 * comes with the program.
 */
@Component
public class Translator {

    public static final String SOURCE = "en";
    private static final List<String> SHIPPED = List.of("hi");
    private static final Logger LOG = LoggerFactory.getLogger(Translator.class);
    private static final Pattern NAME = Pattern.compile("\\{[A-Za-z][A-Za-z0-9]*\\}");

    /** A phrase with names filled into it, such as "was handed to {name}". */
    private record Filled(Pattern form, List<String> names, String english, int fixed) {
    }

    private final Map<String, Map<String, String>> wording = new LinkedHashMap<>();
    private final List<Filled> filled = new ArrayList<>();
    private final ObjectProvider<Wording> changes;

    /** With the shipped wording alone. */
    public Translator(JsonMapper json) {
        this(json, null);
    }

    @Autowired
    Translator(JsonMapper json, ObjectProvider<Wording> changes) {
        this.changes = changes;
        for (var language : SHIPPED) {
            var known = new LinkedHashMap<String, String>();
            for (var file : ShippedFiles.of("server." + language + ".json")) {
                try (var in = file.getInputStream()) {
                    known.putAll(json.readValue(in, new TypeReference<LinkedHashMap<String, String>>() { }));
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
            wording.put(language, known);
        }
        wording.values().stream().flatMap(known -> known.keySet().stream()).distinct().forEach(this::learn);
        filled.sort(Comparator.comparingInt(Filled::fixed).reversed().thenComparing(Filled::english));
    }

    private void learn(String english) {
        var names = NAME.matcher(english).results().map(found -> found.group()).toList();
        if (names.isEmpty()) {
            return;
        }
        var parts = NAME.split(english, -1);
        var fixed = 0;
        var form = new StringBuilder();
        for (var i = 0; i < parts.length; i++) {
            fixed += parts[i].length();
            form.append(i == 0 ? "" : "(.+?)").append(Pattern.quote(parts[i]));
        }
        // A text that is nearly all filled in would match anything.
        if (fixed >= 4) {
            filled.add(new Filled(Pattern.compile(form.toString(), Pattern.DOTALL), names, english, fixed));
        }
    }

    /** What administrators say, if anything; nothing where it cannot be read, so that a refusal is still worded. */
    private <T> T asked(java.util.function.Function<Wording, T> question, T otherwise) {
        try {
            var source = changes == null ? null : changes.getIfAvailable();
            return source == null ? otherwise : question.apply(source);
        } catch (RuntimeException e) {
            LOG.warn("changed wording not read: {}", e.getClass().getSimpleName());
            return otherwise;
        }
    }

    /** The languages people may choose, English first. */
    public List<String> languages() {
        var all = new ArrayList<String>();
        all.add(SOURCE);
        all.addAll(SHIPPED);
        return asked(Wording::offered, List.copyOf(all));
    }

    /** The first language of an Accept-Language header that is offered; English otherwise. */
    public String choose(String accepted) {
        if (accepted == null) {
            return SOURCE;
        }
        var offered = languages();
        for (var part : accepted.split(",")) {
            var tag = part.split(";", 2)[0].strip();
            var base = tag.split("-", 2)[0];
            for (var candidate : new String[] {tag, base}) {
                if (offered.contains(candidate)) {
                    return candidate;
                }
            }
        }
        return SOURCE;
    }

    /** The wording of a sentence in a language, if there is one besides the English itself. */
    private java.util.Optional<String> known(String language, String english) {
        return asked(source -> source.changed(language, english), java.util.Optional.<String>empty())
                .or(() -> java.util.Optional.ofNullable(wording.getOrDefault(language, Map.of()).get(english)));
    }

    /** The sentence in a language; in English where that language lacks it. */
    public String say(String language, Text text) {
        var english = text.message().english();
        var sentence = known(language, english).orElse(english);
        for (var value : text.values().entrySet()) {
            var put = value.getValue() instanceof Sentence inner ? say(language, Text.of(inner))
                    : String.valueOf(value.getValue());
            sentence = sentence.replace("{" + value.getKey() + "}", put);
        }
        return text.subject() == null ? sentence : text.subject() + ": " + sentence;
    }

    /**
     * A phrase of the program's own, given in English, in a language; unchanged where that language lacks it. What was
     * filled into a phrase stays as it is, unless it is itself a phrase.
     */
    public String phrase(String language, String english) {
        var exact = known(language, english);
        if (exact.isPresent()) {
            return exact.get();
        }
        for (var candidate : filled) {
            Matcher found = candidate.form().matcher(english);
            if (found.matches()) {
                var sentence = known(language, candidate.english());
                if (sentence.isEmpty()) {
                    return english;
                }
                var out = sentence.get();
                for (var i = 0; i < candidate.names().size(); i++) {
                    var word = found.group(i + 1);
                    out = out.replace(candidate.names().get(i), known(language, word).orElse(word));
                }
                return out;
            }
        }
        return english;
    }

    /** The shipped wording of a language, by its English. */
    public Map<String, String> wordingOf(String language) {
        return Map.copyOf(wording.getOrDefault(language, Map.of()));
    }
}
