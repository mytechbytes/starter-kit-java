package com.mytechbytes.starterkit.apidoc.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Service;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * The description of the HTTP interface: the core's, openapi.yaml, with the part of each module put in
 * (resources/modules/&lt;name&gt;/openapi.yaml, which holds what is the module's of the tags, paths and shared
 * components).
 */
@Service
public class ApiDocument {

    private final byte[] whole = read();

    public byte[] yaml() {
        return whole.clone();
    }

    private static byte[] read() {
        try {
            var core = new ClassPathResource("openapi.yaml");
            var parts = new ArrayList<>(List.of(
                    new PathMatchingResourcePatternResolver().getResources("classpath*:modules/*/openapi.yaml")));
            parts.removeIf(part -> !part.exists());
            if (parts.isEmpty()) {
                return core.getContentAsByteArray();
            }
            parts.sort(Comparator.comparing(ApiDocument::address));
            var document = load(core);
            for (var part : parts) {
                merge(document, load(part), "");
            }
            var options = new DumperOptions();
            options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
            options.setAllowUnicode(true);
            options.setWidth(120);
            return new Yaml(options).dump(document).getBytes(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String address(Resource part) {
        try {
            return part.getURL().toString();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Map<Object, Object> load(Resource file) throws IOException {
        // Larger than the library takes by itself: the description is the program's own.
        var options = new LoaderOptions();
        options.setCodePointLimit(16 * 1024 * 1024);
        options.setMaxAliasesForCollections(500);
        try (var in = file.getInputStream()) {
            return new Yaml(new SafeConstructor(options)).load(in);
        }
    }

    /** Puts what is in from into the same place in into: lists are joined, and so are maps. Nothing is said twice. */
    @SuppressWarnings("unchecked")
    private static void merge(Map<Object, Object> into, Map<Object, Object> from, String at) {
        for (var entry : from.entrySet()) {
            var there = into.get(entry.getKey());
            var here = at + "/" + entry.getKey();
            if (there == null) {
                into.put(entry.getKey(), entry.getValue());
            } else if (there instanceof Map<?, ?> map && entry.getValue() instanceof Map<?, ?> more) {
                merge((Map<Object, Object>) map, new LinkedHashMap<>((Map<Object, Object>) more), here);
            } else if (there instanceof List<?> list && entry.getValue() instanceof List<?> more) {
                var joined = new ArrayList<Object>(list);
                joined.addAll(more);
                into.put(entry.getKey(), joined);
            } else {
                throw new IllegalStateException("a module's description says " + here + " again");
            }
        }
    }
}
