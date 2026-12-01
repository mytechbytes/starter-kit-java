package com.mytechbytes.starterkit.security.controller;

import java.io.IOException;
import java.util.Set;
import java.util.regex.Pattern;

import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.error.ErrorWriter;
import com.mytechbytes.starterkit.common.text.Message;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Refuses whatever would change something, or take a copy away, while someone looks as another person. It comes after
 * authentication, which says whether they do.
 */
@Component
@Order(1)
class ViewOnlyFilter extends OncePerRequestFilter {

    private static final Set<String> READING = Set.of("GET", "HEAD", "OPTIONS");
    // Switching team changes only the view itself, and signing in leaves it.
    private static final Pattern MAY = Pattern.compile("/api/v1/(teams/[^/]+/switch|auth/(login|otp/request|"
            + "otp/verify|mfa/verify|mfa/passkey|mfa/passkey/options|passkey|passkey/options))");
    // A download takes a copy away, and the audit log records that it did.
    private static final Pattern MAY_NOT = Pattern.compile("/api/v1/(profile/export|admin/audit/export)");

    private final ErrorWriter errors;

    ViewOnlyFilter(ErrorWriter errors) {
        this.errors = errors;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (Principal.current().map(Principal::viewer).isPresent()) {
            // The path as the router reads it, so that no other spelling of an address gets past.
            var path = request.getServletPath().replaceAll("/+$", "");
            if (MAY_NOT.matcher(path).matches()
                    || !READING.contains(request.getMethod()) && !MAY.matcher(path).matches()) {
                errors.write(ApiException.of(ErrorCode.VIEW_ONLY, Message.VIEW_ONLY), request, response);
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
