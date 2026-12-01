package com.mytechbytes.starterkit.users.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "users")
public class User {

    @Id
    private UUID id;

    private String email;

    @Column(name = "email_verified_at")
    private Instant emailVerifiedAt;

    private String phone;

    @Column(name = "phone_verified_at")
    private Instant phoneVerifiedAt;

    @Column(nullable = false)
    private String status;

    @Column(name = "last_active_at")
    private Instant lastActiveAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    /** Set once nothing says whose a deleted account was: it cannot be brought back. */
    @Column(name = "erased_at")
    private Instant erasedAt;

    protected User() {
    }

    public User(UUID id, String status, Instant now) {
        this.id = id;
        this.status = status;
        this.createdAt = now;
    }

    public UUID id() {
        return id;
    }

    public String email() {
        return email;
    }

    public Instant emailVerifiedAt() {
        return emailVerifiedAt;
    }

    public String phone() {
        return phone;
    }

    public String status() {
        return status;
    }

    public Instant lastActiveAt() {
        return lastActiveAt;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public boolean deleted() {
        return deletedAt != null;
    }

    public void email(String address, Instant verified) {
        this.email = address;
        this.emailVerifiedAt = verified;
    }

    public void verified(Instant at) {
        if (emailVerifiedAt == null) {
            emailVerifiedAt = at;
        }
    }

    /** A number is kept only once it has been shown to be the person's. */
    public void phone(String number, Instant verified) {
        this.phone = number;
        this.phoneVerifiedAt = number == null ? null : verified;
    }

    public void status(String next) {
        this.status = next;
    }

    public void active(Instant at) {
        this.lastActiveAt = at;
    }

    public void delete(Instant at) {
        this.deletedAt = at;
    }

    /** An account deleted and not yet erased. */
    public boolean recoverable() {
        return deletedAt != null && erasedAt == null;
    }

    /** Brings a deleted account back. One brought back to be invited has to show its address is its own again. */
    public void restore(String next) {
        deletedAt = null;
        status = next;
        if (next.equals("invited")) {
            emailVerifiedAt = null;
        }
    }

    public void erase(Instant at) {
        this.erasedAt = at;
        this.lastActiveAt = null;
        if (this.deletedAt == null) {
            this.deletedAt = at;
        }
        this.email = null;
        this.emailVerifiedAt = null;
        this.phone = null;
        this.phoneVerifiedAt = null;
        this.status = "deactivated";
    }
}
