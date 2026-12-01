package com.mytechbytes.starterkit.maintenance.controller;

import java.util.stream.Collectors;
import java.util.List;
import com.mytechbytes.starterkit.common.modules.InstalledModule;
import java.io.IOException;
import java.util.Set;

import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorWriter;
import com.mytechbytes.starterkit.maintenance.service.Maintenance;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Refuses changes while maintenance mode is on. It comes after authentication, which says who is asking. */
@Component
@Order(2)
class MaintenanceGate extends OncePerRequestFilter {

    private static final Set<String> READING = Set.of("GET", "HEAD", "OPTIONS");
    /**
     * The changes that go on during maintenance: getting in and out, reporting a fault, and the switch itself, which has
     * a permission of its own.
     */
    private static final Set<String> GOES_ON = Set.of("/api/v1/auth/login", "/api/v1/auth/otp/request",
            "/api/v1/auth/otp/verify", "/api/v1/auth/mfa/verify", "/api/v1/auth/mfa/passkey",
            "/api/v1/auth/mfa/passkey/options", "/api/v1/auth/passkey", "/api/v1/auth/passkey/options",
            "/api/v1/auth/refresh", "/api/v1/auth/logout", "/api/v1/auth/logout-all", "/api/v1/support/end",
            "/api/v1/errors", "/api/v1/admin/maintenance");
    /** What a provider posts after a sign-in, from its own site. */
    private static final String PROVIDER = "/api/v1/auth/oauth/";

    private final Maintenance maintenance;
    private final ErrorWriter errors;

    /** What other systems tell modules, such as news of money, which is taken in whenever it comes. */
    private final Set<String> fromOutside;

    MaintenanceGate(Maintenance maintenance, ErrorWriter errors, List<InstalledModule> modules) {
        this.fromOutside = modules.stream().flatMap(module -> module.fromOutside().stream())
                .collect(Collectors.toUnmodifiableSet());
        this.maintenance = maintenance;
        this.errors = errors;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var path = request.getServletPath().replaceAll("/+$", "");
        if (!READING.contains(request.getMethod()) && path.startsWith("/api/") && !GOES_ON.contains(path)
                && !path.startsWith(PROVIDER) && !fromOutside.contains(path)) {
            try {
                maintenance.check();
            } catch (ApiException refusal) {
                errors.write(refusal, request, response);
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
