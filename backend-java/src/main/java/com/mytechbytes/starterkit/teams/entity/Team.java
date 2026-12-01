package com.mytechbytes.starterkit.teams.entity;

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
@Table(name = "teams")
public class Team {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String slug;

    private String description;

    @Column(name = "owner_user_id", nullable = false)
    private UUID ownerUserId;

    @Column(name = "is_personal", nullable = false)
    private boolean personal;

    @Column(name = "logo_file_id")
    private UUID logoFileId;

    @Column(name = "archived_at")
    private Instant archivedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    /** The team's own choices: "defaultRoleId" and "invitationDays". Left out, the installation's stand. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, Object> settings = new LinkedHashMap<>();

    /** Set by the database. */
    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    protected Team() {
    }

    public Team(UUID id, String name, String slug, String description, UUID ownerUserId, boolean personal) {
        this.id = id;
        this.name = name;
        this.slug = slug;
        this.description = description;
        this.ownerUserId = ownerUserId;
        this.personal = personal;
    }

    public UUID id() {
        return id;
    }

    public String name() {
        return name;
    }

    public UUID logoFileId() {
        return logoFileId;
    }

    public UUID ownerUserId() {
        return ownerUserId;
    }

    public boolean personal() {
        return personal;
    }

    public boolean deleted() {
        return deletedAt != null;
    }

    public UUID defaultRoleId() {
        var value = settings.get("defaultRoleId");
        try {
            return value == null ? null : UUID.fromString(value.toString());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public int invitationDays() {
        return settings.get("invitationDays") instanceof Number days ? days.intValue() : 0;
    }

    public void change(String nextName, String nextDescription, UUID defaultRole, int days) {
        name = nextName;
        description = nextDescription;
        var next = new LinkedHashMap<>(settings);
        next.remove("defaultRoleId");
        next.remove("invitationDays");
        if (defaultRole != null) {
            next.put("defaultRoleId", defaultRole.toString());
        }
        if (days != 0) {
            next.put("invitationDays", days);
        }
        settings = next;
    }

    public void archive(Instant at) {
        archivedAt = at;
    }

    public void owner(UUID userId) {
        ownerUserId = userId;
    }

    public void logo(UUID file) {
        logoFileId = file;
    }

    public Instant archivedAt() {
        return archivedAt;
    }

    /** Brings a deleted team back, under an address nobody else has. Its logo went when it was deleted. */
    public void restore(String address) {
        deletedAt = null;
        slug = address;
        logoFileId = null;
    }

    public String slug() {
        return slug;
    }

    public void delete(Instant now) {
        deletedAt = now;
        logoFileId = null;
    }
}
