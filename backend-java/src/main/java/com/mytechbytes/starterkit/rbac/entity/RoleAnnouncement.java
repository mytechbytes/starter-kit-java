package com.mytechbytes.starterkit.rbac.entity;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A role whose holders are still to be told that what it may do has changed. */
@Entity
@Table(name = "role_announcements")
public class RoleAnnouncement {

    @Id
    @Column(name = "role_id")
    private UUID roleId;

    @Column(name = "editor_id")
    private UUID editorId;

    /** The last holder told: they are told in the order of this identifier. */
    @Column(name = "after_id", nullable = false)
    private UUID afterId;

    protected RoleAnnouncement() {
    }

    public UUID roleId() {
        return roleId;
    }

    public UUID editorId() {
        return editorId;
    }

    public UUID afterId() {
        return afterId;
    }

    public void told(UUID upTo) {
        this.afterId = upTo;
    }
}
