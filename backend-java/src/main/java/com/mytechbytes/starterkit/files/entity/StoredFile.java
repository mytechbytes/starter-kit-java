package com.mytechbytes.starterkit.files.entity;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** An uploaded file: whose it is and where its bytes are. It is a person's or a team's, never both. */
@Entity
@Table(name = "files")
public class StoredFile {

    @Id
    private UUID id;

    @Column(name = "owner_user_id")
    private UUID ownerUserId;

    @Column(name = "team_id")
    private UUID teamId;

    @Column(nullable = false)
    private String kind;

    @Column(name = "storage_key", nullable = false)
    private String storageKey;

    @Column(name = "content_type", nullable = false)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    protected StoredFile() {
    }

    public StoredFile(UUID id, UUID ownerUserId, UUID teamId, String kind, String storageKey, String contentType,
            long sizeBytes) {
        this.id = id;
        this.ownerUserId = ownerUserId;
        this.teamId = teamId;
        this.kind = kind;
        this.storageKey = storageKey;
        this.contentType = contentType;
        this.sizeBytes = sizeBytes;
    }

    public UUID id() {
        return id;
    }

    public UUID ownerUserId() {
        return ownerUserId;
    }

    public UUID teamId() {
        return teamId;
    }

    public String storageKey() {
        return storageKey;
    }

    public String contentType() {
        return contentType;
    }
}
