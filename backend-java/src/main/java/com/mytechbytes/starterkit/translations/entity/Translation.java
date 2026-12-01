package com.mytechbytes.starterkit.translations.entity;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

/** Wording an administrator changed or added. */
@Entity
@Table(name = "translations")
@IdClass(Translation.Name.class)
public class Translation {

    /** The program that reads the wording, the language, and the key. */
    public record Name(String platform, String language, String key) implements Serializable {
    }

    @Id
    private String platform;

    @Id
    private String language;

    @Id
    @Column(name = "key")
    private String key;

    @Column(nullable = false)
    private String value;

    @Column(name = "updated_by")
    private UUID updatedBy;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Translation() {
    }

    public Translation(String platform, String language, String key, String value, UUID updatedBy, Instant now) {
        this.platform = platform;
        this.language = language;
        this.key = key;
        write(value, updatedBy, now);
    }

    public void write(String next, UUID by, Instant now) {
        value = next;
        updatedBy = by;
        updatedAt = now;
    }

    public String key() {
        return key;
    }

    public String value() {
        return value;
    }

    public Instant updatedAt() {
        return updatedAt;
    }
}
