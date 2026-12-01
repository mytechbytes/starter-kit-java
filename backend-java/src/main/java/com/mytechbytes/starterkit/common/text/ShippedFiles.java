package com.mytechbytes.starterkit.common.text;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * The wording that comes with the program: the core's files in resources/i18n, and each module's in
 * resources/modules/&lt;name&gt;/words, named alike.
 */
public final class ShippedFiles {

    private ShippedFiles() {
    }

    /** The files of a name, which may hold "*": the core's first, then each module's. */
    public static List<Resource> of(String name) {
        var resolver = new PathMatchingResourcePatternResolver();
        var found = new ArrayList<Resource>();
        try {
            found.addAll(List.of(resolver.getResources("classpath*:i18n/" + name)));
            found.addAll(List.of(resolver.getResources("classpath*:modules/*/words/" + name)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return found.stream().filter(Resource::exists).toList();
    }
}
