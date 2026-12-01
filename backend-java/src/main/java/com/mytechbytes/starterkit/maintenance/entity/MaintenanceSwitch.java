package com.mytechbytes.starterkit.maintenance.entity;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** There is one switch, and so one row at most. */
@Entity
@Table(name = "maintenance")
public class MaintenanceSwitch {

    @Id
    @Column(name = "one")
    private Boolean one = Boolean.TRUE;

    @Column(nullable = false)
    private boolean enabled;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, String> messages = new LinkedHashMap<>();

    @Column(name = "expected_end")
    private Instant expectedEnd;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "updated_by")
    private UUID updatedBy;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public MaintenanceSwitch() {
    }

    public void set(boolean on, Map<String, String> said, Instant end, Instant since, UUID by, Instant now) {
        enabled = on;
        messages = new LinkedHashMap<>(said);
        expectedEnd = end;
        startedAt = since;
        updatedBy = by;
        updatedAt = now;
    }

    public boolean enabled() {
        return enabled;
    }

    public Map<String, String> messages() {
        return messages;
    }

    public Instant expectedEnd() {
        return expectedEnd;
    }

    public Instant startedAt() {
        return startedAt;
    }
}
