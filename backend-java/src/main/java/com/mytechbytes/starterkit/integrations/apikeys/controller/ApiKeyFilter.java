package com.mytechbytes.starterkit.integrations.apikeys.controller;

import java.io.IOException;
import java.util.List;

import com.mytechbytes.starterkit.integrations.apikeys.service.ApiKeys;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorWriter;
import com.mytechbytes.starterkit.common.web.KeyHeader;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Recognises a program by the API key it brings. A request that brings a key is judged by the key alone: its cookies,
 * if it has any, say nothing.
 */
@Component
@Order(-1)
class ApiKeyFilter extends OncePerRequestFilter {

    private final ApiKeys keys;
    private final ErrorWriter errors;

    ApiKeyFilter(ApiKeys keys, ErrorWriter errors) {
        this.keys = keys;
        this.errors = errors;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var token = KeyHeader.of(request);
        if (!token.isEmpty() && request.getServletPath().startsWith("/api/")) {
            try {
                var context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(
                        new UsernamePasswordAuthenticationToken(keys.authenticate(token), null, List.of()));
                SecurityContextHolder.setContext(context);
            } catch (ApiException refusal) {
                errors.write(refusal, request, response);
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
