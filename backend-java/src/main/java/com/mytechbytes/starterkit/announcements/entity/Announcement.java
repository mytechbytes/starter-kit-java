package com.mytechbytes.starterkit.announcements.entity;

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

@Entity
@Table(name = "announcements")
public class Announcement {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String level;

    @Column(name = "role_id")
    private UUID roleId;

    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    @Column(name = "ends_at")
    private Instant endsAt;

    /** Title and text by language: language, then "title" and "body". English is always there. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, Map<String, String>> texts = new LinkedHashMap<>();

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    protected Announcement() {
    }

    public Announcement(UUID id, UUID createdBy) {
        this.id = id;
        this.createdBy = createdBy;
    }

    public void write(String importance, UUID forRole, Instant from, Instant until,
            Map<String, Map<String, String>> said) {
        level = importance;
        roleId = forRole;
        startsAt = from;
        endsAt = until;
        texts = new LinkedHashMap<>(said);
    }

    public UUID id() {
        return id;
    }

    public String level() {
        return level;
    }

    public Instant startsAt() {
        return startsAt;
    }

    public Map<String, Map<String, String>> texts() {
        return texts;
    }
}
