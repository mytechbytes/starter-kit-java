package com.mytechbytes.starterkit.notifications.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A browser notifications are pushed to, tied to the sign-in that asked. The subscription is encrypted; its address's
 * keyed hash finds it.
 */
@Entity
@Table(name = "push_subscriptions")
public class PushDevice {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "session_id")
    private UUID sessionId;

    @Column(name = "endpoint_hash", nullable = false)
    private byte[] endpointHash;

    @Column(nullable = false)
    private byte[] subscription;

    @Column(nullable = false)
    private String device;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected PushDevice() {
    }

    public UUID id() {
        return id;
    }

    public UUID sessionId() {
        return sessionId;
    }

    public byte[] endpointHash() {
        return endpointHash.clone();
    }

    public byte[] subscription() {
        return subscription.clone();
    }

    public String device() {
        return device;
    }

    public Instant createdAt() {
        return createdAt;
    }
}
