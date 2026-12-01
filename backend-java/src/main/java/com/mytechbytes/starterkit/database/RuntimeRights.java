package com.mytechbytes.starterkit.database;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import javax.sql.DataSource;

/**
 * Gives the account the application runs as what it needs and no more. It reads and writes rows; it cannot change
 * tables or remove the safeguards on them, rewrite or empty the audit log, delete rows of a table whose comment begins
 * "kept:", or say which migrations have run. Run as the owner of the tables, after the migrations, so that new tables
 * are covered.
 */
public final class RuntimeRights {

    /** Says why an account cannot be given the application's rights. */
    public static final class Refused extends RuntimeException {
        Refused(String message) {
            super(message);
        }
    }

    // A name that needs no quoting, so that none can carry anything else into a statement.
    private static final Pattern NAME = Pattern.compile("[a-z_][a-z0-9_]{0,62}");

    // %s is the account.
    private static final List<String> STATEMENTS = List.of(
            "GRANT USAGE ON SCHEMA public TO %s",
            "GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO %s",
            "GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO %s",
            "REVOKE UPDATE, DELETE ON audit_logs FROM %s");

    // Which tables to hold back is asked of the database itself, so that a module's are covered by its migrations
    // alone, and stay covered if the module is later taken out and its tables are left. A table that must keep what is
    // in it gets a comment beginning "kept:" in the migration that adds it.
    private static final String KEPT = "starts_with(obj_description(c.oid, 'pg_class'), 'kept:')";

    private static final String HISTORY = "(c.relname::text = 'flyway_schema_history' "
            + "OR starts_with(c.relname::text, 'flyway_schema_history_'))";

    private RuntimeRights() {
    }

    public static void grant(DataSource owner, String role) throws SQLException {
        if (!NAME.matcher(role).matches()) {
            throw new Refused("the application's account must be named with small letters, digits and \"_\"");
        }
        try (var connection = owner.getConnection()) {
            // In one transaction, so that the application never sees itself with more than it ends with.
            connection.setAutoCommit(false);
            try {
                refuseUnfit(connection, role);
                try (var statement = connection.createStatement()) {
                    for (var sql : STATEMENTS) {
                        statement.execute(sql.formatted(role));
                    }
                    for (var table : tables(connection, KEPT)) {
                        statement.execute("REVOKE DELETE ON " + table + " FROM " + role);
                    }
                    for (var table : tables(connection, HISTORY)) {
                        statement.execute("REVOKE INSERT, UPDATE, DELETE ON " + table + " FROM " + role);
                    }
                }
                connection.commit();
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            }
        }
    }

    /** The tables of the application's schema that meet a condition, ready to be put in a statement. */
    private static List<String> tables(Connection connection, String condition) throws SQLException {
        var query = "SELECT quote_ident(c.relname) FROM pg_class c WHERE c.relnamespace = 'public'::regnamespace "
                + "AND c.relkind IN ('r', 'p') AND " + condition + " ORDER BY 1";
        var names = new ArrayList<String>();
        try (var statement = connection.createStatement(); var result = statement.executeQuery(query)) {
            while (result.next()) {
                names.add(result.getString(1));
            }
        }
        return names;
    }

    /** An account that owns the tables, or can act as their owner, is one nothing can be withheld from. */
    private static void refuseUnfit(Connection connection, String role) throws SQLException {
        String current;
        try (var statement = connection.createStatement(); var result = statement.executeQuery("SELECT current_user")) {
            result.next();
            current = result.getString(1);
        }
        if (current.equals(role)) {
            throw new Refused("\"" + role + "\" owns the tables: the application's account must be another");
        }
        var query = "SELECT rolsuper OR pg_has_role(oid, ?, 'member') FROM pg_roles WHERE rolname = ?";
        try (var statement = connection.prepareStatement(query)) {
            statement.setString(1, current);
            statement.setString(2, role);
            try (var result = statement.executeQuery()) {
                if (!result.next()) {
                    throw new Refused("there is no database role \"" + role + "\": create it first");
                }
                if (result.getBoolean(1)) {
                    throw new Refused("\"" + role
                            + "\" is a superuser or acts as the owner, so rights cannot be withheld from it");
                }
            }
        }
    }
}
