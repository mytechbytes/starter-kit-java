package com.mytechbytes.starterkit.teams.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "team_members")
public class TeamMember {

    public static final String ACTIVE = "active";
    public static final String SUSPENDED = "suspended";
    public static final String REMOVED = "removed";

    @Id
    private UUID id;

    @Column(name = "team_id", nullable = false)
    private UUID teamId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(nullable = false)
    private String status;

    @Column(name = "joined_at", nullable = false)
    private Instant joinedAt;

    @Column(name = "suspended_at")
    private Instant suspendedAt;

    @Column(name = "removed_at")
    private Instant removedAt;

    @Column(name = "added_by")
    private UUID addedBy;

    protected TeamMember() {
    }

    public TeamMember(UUID id, UUID teamId, UUID userId, Instant joinedAt, UUID addedBy) {
        this.id = id;
        this.teamId = teamId;
        this.userId = userId;
        this.status = "active";
        this.joinedAt = joinedAt;
        this.addedBy = addedBy;
    }

    public UUID id() {
        return id;
    }

    public UUID teamId() {
        return teamId;
    }

    public UUID userId() {
        return userId;
    }

    public String status() {
        return status;
    }

    /** Sets where the membership stands, noting when. */
    public void standing(String next, Instant now) {
        status = next;
        suspendedAt = next.equals(SUSPENDED) ? now : null;
        removedAt = next.equals(REMOVED) ? now : null;
    }

    /** Someone who was removed comes back under the same membership. */
    public void rejoin(Instant now, UUID by) {
        standing(ACTIVE, now);
        joinedAt = now;
        addedBy = by;
    }
}
