package com.mytechbytes.starterkit.common.access;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Who is calling. Signing in puts it into Spring Security's context; everything else asks here, and never takes an
 * identity from what a request says about itself. viewer is set while someone else is looking as this user, and key
 * while a program calls with an API key in the user's name; a program has no session.
 */
public record Principal(UUID userId, UUID sessionId, Viewer viewer, Key key) {

    /** Who is looking as the user, from which sign-in, and until when. */
    public record Viewer(UUID userId, UUID sessionId, Instant until) {
    }

    /** The API key a request is made with: the one team it is for, and what it may do there now. */
    public record Key(UUID id, String name, UUID teamId, List<String> permissions) {
    }

    public Principal(UUID userId, UUID sessionId) {
        this(userId, sessionId, null, null);
    }

    public static Principal viewing(UUID userId, UUID sessionId, Viewer viewer) {
        return new Principal(userId, sessionId, viewer, null);
    }

    public static Principal program(UUID userId, Key key) {
        return new Principal(userId, null, null, key);
    }

    public static Optional<Principal> current() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof Principal principal
                ? Optional.of(principal)
                : Optional.empty();
    }
}
