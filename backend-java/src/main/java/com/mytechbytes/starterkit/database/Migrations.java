package com.mytechbytes.starterkit.database;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * The database's shape: the core's migrations in resources/db/core, and each module's own in
 * resources/modules/&lt;name&gt;/db, found there, with a history of its own. Add a file with the next number of its set;
 * never change one that has been released. Applied by the "migrate" command, never by a server as it starts.
 */
public final class Migrations {

    /** One set of migrations. The core's has no name. */
    public record Part(String name, Flyway flyway) {
        public String label() {
            return name.isEmpty() ? "database" : name;
        }
    }

    // A name that can be part of a table's name without quoting.
    private static final Pattern MODULE = Pattern.compile(".*/modules/([a-z][a-z0-9_]{0,30})/db/[^/]+\\.sql");

    private Migrations() {
    }

    /** Every set, in the order they are applied: the core's, then the modules' by name. */
    public static List<Part> on(DataSource data) {
        var parts = new ArrayList<Part>();
        parts.add(new Part("", Flyway.configure()
                .dataSource(data)
                .locations("classpath:db/core")
                .validateMigrationNaming(true)
                .load()));
        for (var module : modules()) {
            parts.add(new Part(module, Flyway.configure()
                    .dataSource(data)
                    .locations("classpath:modules/" + module + "/db")
                    .table("flyway_schema_history_" + module)
                    // The core's tables are there already: a module's history starts before its first migration.
                    .baselineOnMigrate(true)
                    .baselineVersion("0")
                    .validateMigrationNaming(true)
                    .load()));
        }
        return List.copyOf(parts);
    }

    public static void migrate(DataSource data) {
        on(data).forEach(part -> part.flyway().migrate());
    }

    /** How many migrations of any set are still to be applied. */
    public static int pending(DataSource data) {
        return on(data).stream().mapToInt(part -> part.flyway().info().pending().length).sum();
    }

    /** The modules this program is built with that have tables of their own. */
    private static TreeSet<String> modules() {
        try {
            var names = new TreeSet<String>();
            for (var file : new PathMatchingResourcePatternResolver().getResources("classpath*:modules/*/db/*.sql")) {
                var found = MODULE.matcher(file.getURL().toString());
                if (!found.matches()) {
                    throw new IllegalStateException("a module's folder is named with small letters, digits and \"_\": "
                            + file.getFilename());
                }
                names.add(found.group(1));
            }
            return names;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
