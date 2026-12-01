package com.mytechbytes.starterkit.notifications.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/** Every message as it is written in resources/notifications/events.yaml, and in each module's file of the same. */
@Component
public class Catalogue {

    /** What a message says on one channel. A text message has no subject. */
    public record Wording(String subject, String body) {
    }

    /** wording is by channel ("in_app", "email", "sms"), then language. */
    public record Definition(String event, String category, String name, Map<String, String> variables,
            List<String> keep, Map<String, Map<String, Wording>> wording) {
    }

    /** A kind of news people choose about. */
    public record Category(String key, String label, String description) {
    }

    private final Map<String, Definition> definitions = new LinkedHashMap<>();
    private final List<Category> categories;

    public Catalogue() {
        var listed = new ArrayList<Category>();
        read(new ClassPathResource("notifications/events.yaml"), listed);
        var modules = new ArrayList<>(List.of(shipped("classpath*:modules/*/notifications/events.yaml")));
        modules.sort(Comparator.comparing(Resource::getDescription));
        modules.forEach(file -> read(file, listed));
        categories = List.copyOf(listed);
    }

    private static Resource[] shipped(String pattern) {
        try {
            return new PathMatchingResourcePatternResolver().getResources(pattern);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Takes in one file's kinds of news and events. A kind goes before the one it names, or else last. */
    @SuppressWarnings("unchecked")
    private void read(Resource source, List<Category> listed) {
        Map<String, Object> file;
        try (var in = source.getInputStream()) {
            file = new Yaml(new SafeConstructor(new LoaderOptions())).load(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        for (var c : (List<Map<String, String>>) file.getOrDefault("categories", List.of())) {
            var at = listed.stream().map(Category::key).toList().indexOf(c.get("before"));
            listed.add(at < 0 ? listed.size() : at,
                    new Category(c.get("key"), c.get("label"), c.get("description")));
        }
        for (var event : (List<Map<String, Object>>) file.get("events")) {
            var wording = new LinkedHashMap<String, Map<String, Wording>>();
            ((Map<String, Map<String, Map<String, String>>>) event.get("wording")).forEach((channel, languages) -> {
                var byLanguage = new LinkedHashMap<String, Wording>();
                languages.forEach((language, text) -> byLanguage.put(language,
                        new Wording(text.getOrDefault("subject", ""), text.get("body"))));
                wording.put(channel, byLanguage);
            });
            var name = (String) event.get("event");
            if (definitions.put(name, new Definition(name, (String) event.get("category"), (String) event.get("name"),
                    (Map<String, String>) event.getOrDefault("variables", Map.of()),
                    (List<String>) event.getOrDefault("keep", List.of()), wording)) != null) {
                throw new IllegalStateException("the event " + name + " is described twice");
            }
        }
    }

    public Optional<Definition> find(String event) {
        return Optional.ofNullable(definitions.get(event));
    }

    public List<Category> categories() {
        return categories;
    }

    public List<Definition> all() {
        return List.copyOf(definitions.values());
    }
}
