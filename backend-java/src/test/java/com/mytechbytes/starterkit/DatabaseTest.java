package com.mytechbytes.starterkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.repository.AuditLogRepository;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.database.RuntimeRights;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;

/** The safeguards the database holds, and the record of what happened. */
class DatabaseTest extends IntegrationTest {

    @Autowired
    AuditRecorder recorder;

    @Autowired
    AuditLogRepository entries;

    @Autowired
    TransactionTemplate transaction;

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    private static PGSimpleDataSource as(String role, String password) {
        var data = owner();
        data.setUser(role);
        data.setPassword(password);
        return data;
    }

    private static void run(PGSimpleDataSource data, String sql) throws SQLException {
        try (var connection = data.getConnection(); var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    @Test
    void theApplicationsAccountCanWorkButNotRewrite() throws Exception {
        run(owner(), "CREATE ROLE limited LOGIN PASSWORD 'limited-test' NOSUPERUSER NOCREATEDB NOCREATEROLE");
        RuntimeRights.grant(owner(), "limited");
        var application = as("limited", "limited-test");

        var id = UUID.randomUUID();
        run(application, "INSERT INTO audit_logs (id, category, action, target_type) VALUES ('" + id + "', 'admin', 'x.y', 'z')");
        run(application, "SELECT * FROM audit_logs");
        run(application, "INSERT INTO system_settings (key, value) VALUES ('test_key', '1')");
        run(application, "DELETE FROM system_settings WHERE key = 'test_key'");

        for (var forbidden : new String[] {
                "UPDATE audit_logs SET action = 'other'",
                "DELETE FROM audit_logs",
                "TRUNCATE audit_logs",
                "ALTER TABLE audit_logs DISABLE TRIGGER ALL",
                "DROP TRIGGER audit_logs_no_change ON audit_logs",
                "ALTER TABLE users ADD COLUMN mine int",
                "CREATE TABLE mine (id int)",
                "DELETE FROM flyway_schema_history",
                "INSERT INTO flyway_schema_history (installed_rank, description, type, script, installed_by, execution_time, success) "
                        + "VALUES (99, 'x', 'SQL', 'x', 'x', 1, true)",
                "UPDATE flyway_schema_history_maintenance SET success = false",
                "ALTER ROLE CURRENT_USER SUPERUSER"}) {
            assertThatThrownBy(() -> run(application, forbidden)).as(forbidden).isInstanceOf(SQLException.class);
        }
        if (builtWith("billing")) {
            for (var forbidden : new String[] {"DELETE FROM invoices", "DELETE FROM payments", "DELETE FROM checkouts",
                    "DELETE FROM credit_notes", "DELETE FROM flyway_schema_history_billing"}) {
                assertThatThrownBy(() -> run(application, forbidden)).as(forbidden).isInstanceOf(SQLException.class);
            }
        }
    }

    @Test
    void notEvenTheOwnerRewritesTheRecordByAccident() throws Exception {
        recorder.record(AuditEntry.of(AuditEntry.Category.ADMIN, "test.kept", "test", null));
        assertThatThrownBy(() -> run(owner(), "UPDATE audit_logs SET action = 'other'"))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> run(owner(), "DELETE FROM audit_logs")).hasMessageContaining("append-only");
    }

    @Test
    void refusesAnAccountNothingCanBeWithheldFrom() throws Exception {
        run(owner(), "CREATE ROLE powerful SUPERUSER");
        run(owner(), "CREATE ROLE deputy");
        run(owner(), "GRANT " + POSTGRES.getUsername() + " TO deputy");
        for (var unfit : Map.of(
                POSTGRES.getUsername(), "owns the tables",
                "nobody_here", "there is no database role",
                "powerful", "superuser or acts as the owner",
                "deputy", "superuser or acts as the owner",
                "x; DROP TABLE users", "must be named").entrySet()) {
            assertThatThrownBy(() -> RuntimeRights.grant(owner(), unfit.getKey()))
                    .isInstanceOf(RuntimeRights.Refused.class).hasMessageContaining(unfit.getValue());
        }
    }

    @Test
    void recordsWhoDidWhat() {
        var user = activeUser();
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(
                new Principal(user, UUID.randomUUID()), null, java.util.List.of()));
        SecurityContextHolder.setContext(context);

        var id = recorder.record(new AuditEntry(AuditEntry.Category.TEAM, "team.renamed", "team", UUID.randomUUID(), null,
                Map.of("name", "Acme", "members", 3)));

        var kept = entries.findById(id).orElseThrow();
        assertThat(kept.actorUserId()).isEqualTo(user);
        assertThat(kept.action()).isEqualTo("team.renamed");
        assertThat(kept.metadata()).containsEntry("name", "Acme").containsEntry("members", 3);
        assertThat(kept.createdAt()).isNotNull();
    }

    @Test
    void keepsAnEntryOnlyIfTheChangeIsKept() {
        var ids = new java.util.ArrayList<UUID>();
        transaction.executeWithoutResult(status -> {
            ids.add(recorder.record(AuditEntry.of(AuditEntry.Category.ADMIN, "test.undone", "test", null)));
            status.setRollbackOnly();
        });
        assertThat(entries.findById(ids.getFirst())).isEmpty();
    }
}
