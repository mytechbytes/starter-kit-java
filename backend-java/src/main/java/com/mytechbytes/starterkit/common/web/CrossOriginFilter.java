package com.mytechbytes.starterkit.common.web;

import java.util.stream.Collectors;
import java.util.List;
import com.mytechbytes.starterkit.common.modules.InstalledModule;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Set;
import java.util.regex.Pattern;

import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.error.ErrorWriter;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.config.Settings;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Refuses changes started by another site. A change must carry a header that another site's page cannot add without
 * permission, and a browser must say it comes from the application's own origin. Cookies are SameSite as well; this
 * does not rely on that.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 30)
class CrossOriginFilter extends OncePerRequestFilter {

    static final String HEADER = "X-Requested-With";
    private static final Set<String> SAFE = Set.of("GET", "HEAD", "OPTIONS");
    private static final Pattern PROVIDER_CALLBACK = Pattern.compile(
            "/api/v1/auth/oauth/(google|microsoft|apple)/callback");

    private final String origin;
    private final ErrorWriter errors;

    /** Those a module's other systems post to. */
    private final Set<String> fromOutside;

    CrossOriginFilter(Settings settings, ErrorWriter errors, List<InstalledModule> modules) {
        this.fromOutside = modules.stream().flatMap(module -> module.fromOutside().stream())
                .collect(Collectors.toUnmodifiableSet());
        this.origin = settings.appOrigin();
        this.errors = errors;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var header = request.getHeader(HEADER);
        // The check is about what a browser sends by itself, and no browser adds a key by itself: another site cannot
        // make one send the header without this application allowing it, which it never does.
        if (!SAFE.contains(request.getMethod()) && !fromProvider(request) && KeyHeader.of(request).isEmpty()
                && (header == null || header.isEmpty() || !fromUs(request))) {
            errors.write(ApiException.of(HttpStatus.FORBIDDEN, ErrorCode.CROSS_ORIGIN_REFUSED, Message.CROSS_ORIGIN),
                    request, response);
            return;
        }
        chain.doFilter(request, response);
    }

    /**
     * The addresses another site posts to: a provider's page after a sign-in, where the state it brings and the
     * browser's cookie protect it, and those modules name, each proving itself.
     */
    private boolean fromProvider(HttpServletRequest request) {
        return request.getMethod().equals("POST") && (PROVIDER_CALLBACK.matcher(request.getRequestURI()).matches()
                || fromOutside.contains(request.getRequestURI()));
    }

    private boolean fromUs(HttpServletRequest request) {
        var from = request.getHeader("Origin");
        if (origin.equals(from)) {
            return true;
        }
        var site = request.getHeader("Sec-Fetch-Site");
        if (site != null && !site.isEmpty()) {
            return site.equals("same-origin") || site.equals("none");
        }
        if (from == null || from.isEmpty()) {
            return true; // not a browser, which would have said
        }
        try {
            var authority = new URI(from).getRawAuthority();
            return authority != null && authority.equals(request.getHeader("Host"));
        } catch (URISyntaxException e) {
            return false;
        }
    }
}
