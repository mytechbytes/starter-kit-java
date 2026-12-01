package com.mytechbytes.starterkit.security.controller;

import com.mytechbytes.starterkit.common.modules.InstalledModule;
import java.util.HashSet;
import java.io.IOException;
import java.util.List;
import java.util.Set;

import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.error.ErrorWriter;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.common.web.KeyHeader;
import com.mytechbytes.starterkit.security.service.SessionService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Recognises callers by their cookies, and says who they are to the rest of the application. */
@Component
@Order(0)
class AuthenticationFilter extends OncePerRequestFilter {

    /**
     * Addresses that work on the cookies themselves: asking for new tokens is not activity, or an idle session would
     * renew itself by asking whether it may be renewed. Ending a view works however it stands.
     */
    private static final Set<String> ON_THE_COOKIES = Set.of("/api/v1/auth/refresh", "/api/v1/auth/logout",
            "/api/v1/support/end");
    /** Addresses that answer everyone alike, and so need not know who asks. */
    private static final Set<String> FOR_ANYONE = Set.of("/api/v1/openapi.yaml", "/api/v1/features",
            "/api/v1/errors");

    private final SessionService sessions;
    private final SessionCookies cookies;
    private final ErrorWriter errors;

    private final Set<String> forAnyone;

    AuthenticationFilter(SessionService sessions, SessionCookies cookies, ErrorWriter errors,
            List<InstalledModule> modules) {
        var open = new HashSet<>(FOR_ANYONE);
        modules.forEach(module -> open.addAll(module.forAnyone()));
        this.forAnyone = Set.copyOf(open);
        this.sessions = sessions;
        this.cookies = cookies;
        this.errors = errors;
    }

    private boolean unasked(String path) {
        return ON_THE_COOKIES.contains(path) || forAnyone.contains(path) || path.startsWith("/api/v1/i18n/");
    }

    private static void is(Principal who) {
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(who, null, List.of()));
        SecurityContextHolder.setContext(context);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // A program is who its key says, whatever cookies come with it: the keys' own filter has said so.
        if (!unasked(request.getRequestURI()) && KeyHeader.of(request).isEmpty()) {
            var view = cookies.support(request);
            if (!view.isEmpty()) {
                // A view that no longer holds is said to have ended, and the request is not carried out as whoever was
                // looking.
                var who = sessions.identifyView(view);
                if (who.isEmpty()) {
                    cookies.clearSupport(response);
                    errors.write(ApiException.of(ErrorCode.SUPPORT_ENDED, Message.VIEW_ENDED), request, response);
                    return;
                }
                is(who.get());
            } else {
                var token = cookies.access(request);
                if (!token.isEmpty()) {
                    sessions.identify(token).ifPresent(AuthenticationFilter::is);
                }
            }
        }
        chain.doFilter(request, response);
    }
}
