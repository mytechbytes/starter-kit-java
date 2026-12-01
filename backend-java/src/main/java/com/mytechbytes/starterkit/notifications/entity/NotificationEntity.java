package com.mytechbytes.starterkit.notifications.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** What a person is told inside the application. */
@Entity
@Table(name = "notifications")
public class NotificationEntity {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "team_id")
    private UUID teamId;

    @Column(nullable = false)
    private String category;

    @Column(name = "event_type", nullable = false)
    private String eventType;

    @Column(nullable = false)
    private String title;

    @Column(nullable = false)
    private String body;

    private String link;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected NotificationEntity() {
    }

    public NotificationEntity(UUID id, UUID userId, UUID teamId, String category, String eventType, String title,
            String body, String link, Instant createdAt) {
        this.id = id;
        this.userId = userId;
        this.teamId = teamId;
        this.category = category;
        this.eventType = eventType;
        this.title = title;
        this.body = body;
        this.link = link;
        this.createdAt = createdAt;
    }
}
