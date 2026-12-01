package com.mytechbytes.starterkit.rbac.entity;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** The one platform role of a user. */
@Entity
@Table(name = "user_roles")
public class UserRole {

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "role_id", nullable = false)
    private UUID roleId;

    @Column(name = "assigned_by")
    private UUID assignedBy;

    protected UserRole() {
    }

    public UserRole(UUID userId, UUID roleId, UUID assignedBy) {
        this.userId = userId;
        this.roleId = roleId;
        this.assignedBy = assignedBy;
    }

    public UUID roleId() {
        return roleId;
    }

    public void change(UUID role, UUID by) {
        this.roleId = role;
        this.assignedBy = by;
    }
}
