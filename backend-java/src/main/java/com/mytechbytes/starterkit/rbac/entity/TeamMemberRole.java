package com.mytechbytes.starterkit.rbac.entity;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** The one role of a member in a team. */
@Entity
@Table(name = "team_member_roles")
public class TeamMemberRole {

    @Id
    @Column(name = "member_id")
    private UUID memberId;

    @Column(name = "team_id", nullable = false)
    private UUID teamId;

    @Column(name = "role_id", nullable = false)
    private UUID roleId;

    @Column(name = "assigned_by")
    private UUID assignedBy;

    protected TeamMemberRole() {
    }

    public TeamMemberRole(UUID memberId, UUID teamId, UUID roleId, UUID assignedBy) {
        this.memberId = memberId;
        this.teamId = teamId;
        this.roleId = roleId;
        this.assignedBy = assignedBy;
    }
}
