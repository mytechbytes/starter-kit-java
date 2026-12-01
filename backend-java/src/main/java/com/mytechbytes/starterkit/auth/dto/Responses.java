package com.mytechbytes.starterkit.auth.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.mytechbytes.starterkit.users.dto.UserResponse;

/** The answers of the sign-in addresses. */
public final class Responses {

    private Responses() {
    }

    public record Country(String code, String dialCode) {
    }

    public record Mobile(String defaultCountry, List<Country> countries) {
    }

    public record Captcha(String siteKey) {
    }

    /**
     * What the sign-in screens need before anyone is signed in. mobile and captcha are null where switched off; modules
     * are the optional ones the server is built with.
     */
    public record Config(boolean allowRegistration, List<String> requiredFields, List<String> providers, Mobile mobile,
            boolean passkeys, Captcha captcha, List<String> modules) {
    }

    public record Team(UUID id, String name, String slug, boolean isPersonal, String logoUrl, UUID roleId,
            String roleName) {
    }

    public record Support(String byName, Instant endsAt) {
    }

    /** Who is signed in. */
    public record Session(UserResponse user, String timezone, String language, List<String> permissions,
            List<Team> teams, UUID activeTeamId, List<String> teamPermissions, Support support) {
    }

    /** Answers every step of signing in or joining. session comes with "signed_in". */
    public record Result(String status, @JsonInclude(JsonInclude.Include.NON_NULL) Session session) {
    }

    public record EmailLink(String email, String purpose) {
    }

    public record Address(String email) {
    }

    public record CodeSent(String phone, long resendAfterSeconds, long expiresInSeconds) {
    }

    public record Registration(String method, String phone, String email, boolean emailLocked, String firstName,
            String lastName, List<String> requiredFields) {
    }

    public record PendingLink(String provider, String email) {
    }
}
