package com.mytechbytes.starterkit.admin.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.mytechbytes.starterkit.auth.dto.Connection;
import com.mytechbytes.starterkit.auth.dto.ConsentView;
import com.mytechbytes.starterkit.users.dto.UserResponse;

/** What the administration screens show. */
public final class AdminViews {

    private AdminViews() {
    }

    /**
     * How an account came to be. addedBy names the administrator who made it, if one did; firstMethod is how its person
     * first signed in, empty if they never have.
     */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Registration(String addedBy, Instant invitedAt, Instant invitationExpiresAt, Instant acceptedAt,
            String firstMethod, Instant firstSignInAt, Instant emailVerifiedAt, Instant phoneVerifiedAt) {
    }

    /** emailProposed is said after a change only: a link went to the new address. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record UserDetail(UserResponse user, String firstName, String lastName, String company, String timezone,
            String language, String country, boolean manageable, boolean viewable, boolean twoStep,
            List<Connection> providers, List<ConsentView> consents, Registration registration,
            @JsonInclude(JsonInclude.Include.NON_NULL) Boolean emailProposed) {

        public UserDetail proposed(boolean linkSent) {
            return new UserDetail(user, firstName, lastName, company, timezone, language, country, manageable,
                    viewable, twoStep, providers, consents, registration, linkSent);
        }
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record UserTeam(UUID memberId, UUID teamId, String teamName, String roleName, String status, boolean isOwner,
            boolean isPersonal, Instant joinedAt, Instant archivedAt) {
    }

    /** Something that happened. actor is empty for what the program did itself. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Activity(UUID id, String action, String description, String actor, String targetName, Instant at) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record AuditEntryView(UUID id, String action, String description, String actor, String targetName,
            Instant at, String category, UUID actorId, String targetType, UUID targetId, UUID teamId, String teamName,
            String ip, String device, Map<String, Object> metadata) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Team(UUID id, String name, String description, UUID ownerId, String ownerName, String ownerEmail,
            long memberCount, boolean isPersonal, String planName, Instant archivedAt, Instant createdAt) {
    }

    /** Someone who has a role: for a team role, in one team. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Holder(UUID userId, String name, String email, String status, UUID teamId, String teamName,
            UUID memberId) {
    }

    /** An email or text message the application sent or means to send. What it said is not kept readable. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Delivery(UUID id, Instant createdAt, String channel, String destination, String event, String name,
            UUID userId, String userName, String status, int attempts, String lastError, Instant sentAt) {
    }

    /** An account deleted and not yet erased. restorable is false for a registration that was never confirmed. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record DeletedAccount(UUID id, String name, String email, String phone, String roleName, Instant deletedAt,
            boolean restorable) {
    }

    /**
     * A deleted team. memberCount is how many would come back with it; restorable is false while the owner's account is
     * deleted.
     */
    public record DeletedTeam(UUID id, String name, String ownerName, long memberCount, Instant deletedAt,
            boolean restorable) {
    }

    /** Something the application depends on: ok, degraded or down, and in general words what is wrong. */
    public record HealthItem(String name, String status, String detail) {
    }
}
