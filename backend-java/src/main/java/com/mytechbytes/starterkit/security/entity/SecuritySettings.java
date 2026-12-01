package com.mytechbytes.starterkit.security.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A person's authenticator app. The secret is encrypted and bound to them. */
@Entity
@Table(name = "user_security_settings")
public class SecuritySettings {

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "totp_secret_encrypted", nullable = false)
    private byte[] secret;

    @Column(name = "totp_enabled_at", nullable = false)
    private Instant enabledAt;

    /** The time step of the last code accepted, so that no code works twice. */
    @Column(name = "totp_last_step", nullable = false)
    private long lastStep;

    protected SecuritySettings() {
    }

    public SecuritySettings(UUID userId, byte[] secret, Instant enabledAt, long lastStep) {
        this.userId = userId;
        this.secret = secret.clone();
        this.enabledAt = enabledAt;
        this.lastStep = lastStep;
    }

    public byte[] secret() {
        return secret.clone();
    }

    public Instant enabledAt() {
        return enabledAt;
    }
}
