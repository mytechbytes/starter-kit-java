package com.mytechbytes.starterkit.common.text;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class TranslatorTest {

    private final Translator translator = new Translator(JsonMapper.builder().build());

    private static List<String> names(String sentence) {
        var found = new ArrayList<>(Pattern.compile("\\{[A-Za-z0-9]+}").matcher(sentence).results()
                .map(match -> match.group()).toList());
        Collections.sort(found);
        return found;
    }

    @Test
    void everySentenceHasHindiThatFillsInTheSameNames() {
        var hindi = translator.wordingOf("hi");
        var sentences = sentences();
        assertThat(sentences).contains(Message.CHECK_FIELDS);
        for (var message : sentences) {
            assertThat(hindi).as(message.english()).containsKey(message.english());
            assertThat(names(hindi.get(message.english()))).as(message.english()).isEqualTo(names(message.english()));
        }
        var said = sentences.stream().map(Sentence::english).toList();
        assertThat(hindi.keySet()).as("wording for a sentence the server no longer says").isSubsetOf(said);
    }

    /** The core's sentences and those of every module. */
    private static List<Sentence> sentences() {
        return new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.mytechbytes.starterkit").stream()
                .filter(type -> type.isEnum() && type.isAssignableTo(Sentence.class))
                .flatMap(type -> Arrays.stream((Sentence[]) type.reflect().getEnumConstants()))
                .toList();
    }

    @Test
    void choosesALanguageItHas() {
        assertThat(translator.choose("hi-IN,en;q=0.5")).isEqualTo("hi");
        assertThat(translator.choose("fr, en-GB")).isEqualTo("en");
        assertThat(translator.choose("fr")).isEqualTo("en");
        assertThat(translator.choose(null)).isEqualTo("en");
    }

    @Test
    void fillsInWhatIsSaidInTheSameLanguage() {
        var text = Text.of(Message.TOO_MANY, Map.of("n", 2, "unit", Message.MINUTES));
        assertThat(translator.say("en", text)).isEqualTo("Too many attempts. Try again in 2 minutes.");
        assertThat(translator.say("hi", text)).isEqualTo("बहुत ज़्यादा कोशिशें। 2 मिनट बाद फिर कोशिश करें।");
    }
}
