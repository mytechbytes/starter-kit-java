package com.mytechbytes.starterkit.integrations.webhooks.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** One event on its way to one webhook. */
@Entity
@Table(name = "webhook_deliveries")
public class WebhookDelivery {

    @Id
    private UUID id;

    @Column(name = "webhook_id", nullable = false, updatable = false)
    private UUID webhookId;

    @Column(nullable = false, updatable = false)
    private String event;

    /** What is sent, as it was when the event happened. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, updatable = false)
    private String payload;

    @Column(nullable = false)
    private String status = "pending";

    @Column(nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "response_status")
    private Integer responseStatus;

    @Column(name = "last_error")
    private String lastError;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    protected WebhookDelivery() {
    }

    public WebhookDelivery(UUID id, UUID webhookId, String event, String payload, Instant now) {
        this.id = id;
        this.webhookId = webhookId;
        this.event = event;
        this.payload = payload;
        this.nextAttemptAt = now;
        this.createdAt = now;
    }

    /** Takes it up, so that nobody else sends it before the lease ends, and counts the attempt. */
    public void claim(Instant until) {
        status = "sending";
        attempts++;
        nextAttemptAt = until;
    }

    public void finish(String outcome, Integer answered, String problem, Instant now) {
        status = outcome;
        responseStatus = answered;
        lastError = problem;
        sentAt = outcome.equals("sent") ? now : null;
    }

    public void retry(Instant at, Integer answered, String problem) {
        status = "pending";
        nextAttemptAt = at;
        responseStatus = answered;
        lastError = problem;
    }

    public UUID id() {
        return id;
    }

    public UUID webhookId() {
        return webhookId;
    }

    public String event() {
        return event;
    }

    public String payload() {
        return payload;
    }

    public String status() {
        return status;
    }

    public int attempts() {
        return attempts;
    }

    public Instant nextAttemptAt() {
        return nextAttemptAt;
    }

    public Integer responseStatus() {
        return responseStatus;
    }

    public String lastError() {
        return lastError;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant sentAt() {
        return sentAt;
    }
}
