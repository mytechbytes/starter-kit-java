package com.mytechbytes.starterkit.notifications.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A message to be sent. Its content is encrypted, as it can hold a link or a code, and erased once done with. */
@Entity
@Table(name = "notification_deliveries")
public class Delivery {

    @Id
    private UUID id;

    @Column(name = "user_id")
    private UUID userId;

    @Column(nullable = false)
    private String channel;

    @Column(nullable = false)
    private String destination;

    @Column(name = "event_type", nullable = false)
    private String eventType;

    @Column(name = "content_encrypted")
    private byte[] content;

    @Column(nullable = false)
    private String status;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "last_error")
    private String lastError;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "notification_id")
    private UUID notificationId;

    protected Delivery() {
    }

    public Delivery(UUID id, UUID userId, String channel, String destination, String eventType, byte[] content,
            Instant now, Instant expiresAt, UUID notificationId) {
        this.id = id;
        this.userId = userId;
        this.channel = channel;
        this.destination = destination;
        this.eventType = eventType;
        this.content = content;
        this.status = "pending";
        this.nextAttemptAt = now;
        this.expiresAt = expiresAt;
        this.notificationId = notificationId;
    }

    public UUID id() {
        return id;
    }

    public String channel() {
        return channel;
    }

    public String destination() {
        return destination;
    }

    public String eventType() {
        return eventType;
    }

    public byte[] content() {
        return content;
    }

    public int attempts() {
        return attempts;
    }

    public UUID notificationId() {
        return notificationId;
    }

    public Instant expiresAt() {
        return expiresAt;
    }

    /** Taken by a worker: should it stop part of the way, the message is taken again after a while. */
    public void claim(Instant again) {
        this.status = "sending";
        this.attempts++;
        this.nextAttemptAt = again;
    }

    public void retry(Instant at, String why) {
        this.status = "pending";
        this.nextAttemptAt = at;
        this.lastError = why;
    }

    /** Done with: sent, failed or skipped. What it said is erased. */
    public void finish(String outcome, String why, Instant now) {
        this.status = outcome;
        this.lastError = why;
        this.content = null;
        this.sentAt = outcome.equals("sent") ? now : null;
    }
}
