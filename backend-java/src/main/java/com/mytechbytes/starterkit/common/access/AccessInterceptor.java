package com.mytechbytes.starterkit.common.access;

import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.text.Message;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Holds every address to the rule it declares, before it runs. An address without a rule answers nobody: forgetting one
 * closes the address, and a test fails for it.
 */
@Component
public class AccessInterceptor implements HandlerInterceptor {

    private static final Logger LOG = LoggerFactory.getLogger(AccessInterceptor.class);

    private final Permissions permissions;

    AccessInterceptor(Permissions permissions) {
        this.permissions = permissions;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // An answer that stayed open comes back this way to finish; it was allowed when it began.
        if (request.getDispatcherType() == DispatcherType.ASYNC) {
            return true;
        }
        if (!(handler instanceof HandlerMethod method)) {
            throw ApiException.notFound();
        }
        // A key calls only the addresses that say they take one, whatever it holds.
        if (Principal.current().map(Principal::key).isPresent()
                && method.getMethodAnnotation(OpenToKeys.class) == null) {
            throw ApiException.of(ErrorCode.FORBIDDEN, Message.KEY_CANNOT);
        }
        if (method.getMethodAnnotation(OpenToAll.class) != null) {
            return true;
        }
        var signedIn = method.getMethodAnnotation(SignedIn.class);
        var permission = method.getMethodAnnotation(RequiresPermission.class);
        var inTeam = method.getMethodAnnotation(RequiresTeamPermission.class);
        if (signedIn == null && permission == null && inTeam == null) {
            LOG.error("an address declares no rule of access: {}", method.getShortLogMessage());
            throw ApiException.forbidden();
        }
        var caller = Principal.current().orElseThrow(ApiException::unauthorized);
        if (permission != null) {
            permissions.require(caller.userId(), permission.value());
        }
        if (inTeam != null) {
            permissions.requireInTeam(caller.userId(), teamId(request), inTeam.value());
        }
        return true;
    }

    private static UUID teamId(HttpServletRequest request) {
        if (request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) instanceof Map<?, ?> variables
                && variables.get("teamId") instanceof String value && value.length() == 36) {
            try {
                return UUID.fromString(value);
            } catch (IllegalArgumentException e) {
                throw ApiException.notFound();
            }
        }
        throw ApiException.notFound();
    }
}
