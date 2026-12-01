package com.mytechbytes.starterkit.auth.entity;

import java.net.InetAddress;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** A record of a code asked for. The live code is in Redis and never here. */
@Entity
@Table(name = "otp_verifications")
public class CodeRecord {

    @Id
    private UUID id;

    @Column(name = "user_id")
    private UUID userId;

    @Column(nullable = false)
    private String purpose;

    @Column(nullable = false)
    private String phone;

    @Column(nullable = false)
    private String status;

    @Column(nullable = false)
    private int attempts;

    @JdbcTypeCode(SqlTypes.INET)
    private InetAddress ip;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "verified_at")
    private Instant verifiedAt;

    protected CodeRecord() {
    }

    public CodeRecord(UUID id, UUID userId, String purpose, String phone, InetAddress ip, Instant now,
            Instant expiresAt) {
        this.id = id;
        this.userId = userId;
        this.purpose = purpose;
        this.phone = phone;
        this.status = "sent";
        this.ip = ip;
        this.createdAt = now;
        this.expiresAt = expiresAt;
    }

    public void tried(String outcome, Instant at) {
        attempts++;
        status = outcome;
        if (outcome.equals("verified")) {
            verifiedAt = at;
        }
    }
}
