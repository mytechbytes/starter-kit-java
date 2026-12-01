package com.mytechbytes.starterkit.auth.service;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import com.mytechbytes.starterkit.common.access.Principal;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/** Does something as a person who has just proved who they are, so that the record names them. */
final class Acting {

    private Acting() {
    }

    static <T> T as(UUID userId, Supplier<T> what) {
        var before = SecurityContextHolder.getContext();
        var current = Principal.current().map(Principal::sessionId).orElse(null);
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(
                new UsernamePasswordAuthenticationToken(new Principal(userId, current), null, List.of()));
        SecurityContextHolder.setContext(context);
        try {
            return what.get();
        } finally {
            SecurityContextHolder.setContext(before);
        }
    }

    static void as(UUID userId, Runnable what) {
        as(userId, () -> {
            what.run();
            return null;
        });
    }
}
