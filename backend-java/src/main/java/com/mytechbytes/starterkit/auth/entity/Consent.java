package com.mytechbytes.starterkit.auth.entity;

import java.net.InetAddress;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "consents")
public class Consent {

    @Id
    private UUID id;

    @Column(name = "user_id")
    private UUID userId;

    private String document;

    private String version;

    protected Consent() {
    }

    public UUID id() {
        return id;
    }
}
