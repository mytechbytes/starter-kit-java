package com.mytechbytes.starterkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.mytechbytes.starterkit.database.Migrations;
import com.mytechbytes.starterkit.database.RuntimeRights;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The record of what the migrations make: tables, columns, rules, indexes, triggers, functions, the application's
 * rights and the rows that come with them. A change to any of it shows here, line by line, so that reorganising the
 * migrations cannot quietly change what they make. After a change that is meant:
 *
 * <pre>RECORD_DATABASE=1 mvn test -Dtest=DatabaseRecordTest</pre>
 *
 * The record's first line names the modules it was made with. A program built without one of them makes less, so the
 * test is skipped there.
 */
class DatabaseRecordTest extends IntegrationTest {

    private static final Path RECORD = Path.of("src/test/resources/database.record");

    // The tables that say which migrations have run are the migrator's own, not part of what it makes.
    private static final String NOT_HISTORY = " NOT LIKE 'flyway\\_schema\\_history%'";

    private static final String APPLICATION = "recorded_application";

    // Begins the record's first line.
    private static final String MODULES = "== modules:";

    /** A database no other test has written to. */
    private static PGSimpleDataSource fresh() throws Exception {
        new JdbcTemplate(owner()).execute("CREATE DATABASE recorded");
        var data = owner();
        data.setDatabaseName("recorded");
        Migrations.migrate(data);
        new JdbcTemplate(owner()).execute("CREATE ROLE " + APPLICATION + " LOGIN PASSWORD 'recorded-test'");
        RuntimeRights.grant(data, APPLICATION);
        return data;
    }

    @Test
    void theDatabaseIsAsRecorded() throws Exception {
        var source = fresh();
        var database = new JdbcTemplate(source);
        var built = Migrations.on(source).stream().map(Migrations.Part::name).filter(name -> !name.isEmpty()).toList();
        var made = new ArrayList<String>();
        made.add(MODULES + " " + String.join(" ", built));
        section(made, database, "extensions", "SELECT extname::text FROM pg_extension ORDER BY 1");
        // By name, not by place: the order of a table's columns is not part of what is promised.
        section(made, database, "columns", """
                SELECT format('%s.%s %s(%s) null=%s default=%s', table_name, column_name, data_type, udt_name, is_nullable,
                    coalesce(column_default, '-'))
                FROM information_schema.columns WHERE table_schema = 'public' AND table_name""" + NOT_HISTORY + """
                 ORDER BY table_name COLLATE "C", column_name COLLATE "C"\
                """);
        section(made, database, "constraints", """
                SELECT format('%s %s %s', c.relname, k.conname, pg_get_constraintdef(k.oid))
                FROM pg_constraint k JOIN pg_class c ON c.oid = k.conrelid
                WHERE k.connamespace = 'public'::regnamespace AND c.relname""" + NOT_HISTORY + """
                 ORDER BY c.relname COLLATE "C", k.conname COLLATE "C"\
                """);
        section(made, database, "indexes",
                "SELECT indexdef FROM pg_indexes WHERE schemaname = 'public' AND tablename" + NOT_HISTORY
                        + " ORDER BY tablename COLLATE \"C\", indexname COLLATE \"C\"");
        section(made, database, "triggers", """
                SELECT pg_get_triggerdef(g.oid) FROM pg_trigger g JOIN pg_class c ON c.oid = g.tgrelid
                WHERE NOT g.tgisinternal AND c.relnamespace = 'public'::regnamespace
                ORDER BY c.relname COLLATE "C", g.tgname COLLATE "C"\
                """);
        section(made, database, "functions", """
                SELECT pg_get_functiondef(p.oid) FROM pg_proc p
                WHERE p.pronamespace = 'public'::regnamespace AND p.prokind = 'f'
                  AND NOT EXISTS (SELECT 1 FROM pg_depend d WHERE d.objid = p.oid AND d.deptype = 'e')
                ORDER BY p.proname COLLATE "C"\
                """);
        section(made, database, "sequences",
                "SELECT sequencename::text FROM pg_sequences WHERE schemaname = 'public' ORDER BY 1");
        section(made, database, "rights of the application", """
                SELECT format('%s %s', table_name, string_agg(privilege_type, ',' ORDER BY privilege_type))
                FROM information_schema.role_table_grants
                WHERE grantee = '""" + APPLICATION + "' AND table_schema = 'public' AND table_name" + NOT_HISTORY
                + " GROUP BY table_name ORDER BY table_name COLLATE \"C\"");

        var tables = database.queryForList("SELECT tablename::text FROM pg_tables WHERE schemaname = 'public' "
                + "AND tablename" + NOT_HISTORY + " ORDER BY tablename COLLATE \"C\"", String.class);
        for (var table : tables) {
            if (database.queryForObject("SELECT count(*) FROM " + table, Long.class) == 0) {
                continue;
            }
            // Times and the identifiers made up as rows are added differ from one database to the next.
            var rows = switch (table) {
                case "permissions" -> "SELECT (to_jsonb(t) - 'created_at' - 'updated_at' - 'id')::text AS line FROM permissions t";
                case "role_permissions" -> """
                        SELECT format('%s may %s.%s.%s.%s', r.key, p.scope, p.module, p.resource, p.action) AS line
                        FROM role_permissions g JOIN roles r ON r.id = g.role_id JOIN permissions p ON p.id = g.permission_id\
                        """;
                default -> "SELECT (to_jsonb(t) - 'created_at' - 'updated_at')::text AS line FROM " + table + " t";
            };
            section(made, database, "rows of " + table,
                    "SELECT line FROM (" + rows + ") found ORDER BY line COLLATE \"C\"");
        }

        var text = String.join("\n", made) + "\n";
        if (System.getenv("RECORD_DATABASE") != null) {
            Files.writeString(RECORD, text, StandardCharsets.UTF_8);
            return;
        }
        var recorded = Files.readString(RECORD, StandardCharsets.UTF_8);
        for (var name : recorded.lines().findFirst().orElse("").substring(MODULES.length()).strip().split(" ")) {
            Assumptions.assumeTrue(built.contains(name), "the record was made with " + name + ", not part of this program");
        }
        assertThat(difference(recorded, text)).as("recorded in %s, but not made", RECORD).isEmpty();
        assertThat(difference(text, recorded)).as("made, but not recorded in %s", RECORD).isEmpty();
    }

    private static void section(List<String> out, JdbcTemplate database, String title, String query) {
        out.add("== " + title);
        database.queryForList(query, String.class).forEach(line -> out.add(line.stripTrailing()));
    }

    /** The lines of one text that the other does not have, as often as it does not have them. */
    private static List<String> difference(String of, String without) {
        var rest = new ArrayList<>(without.lines().toList());
        return of.lines().filter(line -> !rest.remove(line)).toList();
    }
}
