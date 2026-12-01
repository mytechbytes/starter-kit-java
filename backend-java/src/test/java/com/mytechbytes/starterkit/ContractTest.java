package com.mytechbytes.starterkit;

import static org.assertj.core.api.Assertions.assertThat;

import com.mytechbytes.starterkit.apidoc.service.ApiDocument;
import java.io.ByteArrayInputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import com.mytechbytes.starterkit.common.access.OpenToAll;
import com.mytechbytes.starterkit.common.access.RequiresPermission;
import com.mytechbytes.starterkit.common.access.RequiresTeamPermission;
import com.mytechbytes.starterkit.common.access.SignedIn;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.yaml.snakeyaml.Yaml;

/** The addresses, their rules of access and the description, kept in step. */
class ContractTest extends IntegrationTest {

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping mappings;

    private Map<String, HandlerMethod> addresses() {
        var found = new java.util.TreeMap<String, HandlerMethod>();
        mappings.getHandlerMethods().forEach((mapping, handler) -> {
            if (!handler.getBeanType().getPackageName().startsWith("com.mytechbytes")) {
                return;
            }
            var methods = mapping.getMethodsCondition().getMethods();
            assertThat(methods).as("%s says no method", handler).isNotEmpty();
            for (var method : methods) {
                for (var path : mapping.getPathPatternsCondition().getPatternValues()) {
                    found.put(method + " " + path, handler);
                }
            }
        });
        return found;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> document() throws Exception {
        // As served: the core's with each module's part.
        try (var file = new ByteArrayInputStream(new ApiDocument().yaml())) {
            return new Yaml().load(file);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void theDescriptionNamesTheSameAddresses() throws Exception {
        var described = new TreeSet<String>();
        var names = new TreeSet<String>();
        ((Map<String, Map<String, Object>>) document().get("paths")).forEach((path, operations) ->
                operations.forEach((method, operation) -> {
                    described.add(method.toUpperCase() + " " + path);
                    var details = (Map<String, Object>) operation;
                    assertThat(details).as(path).containsKeys("summary", "operationId", "responses");
                    assertThat(names.add((String) details.get("operationId"))).as("a name used twice: %s", path).isTrue();
                }));
        assertThat(described).isEqualTo(addresses().keySet());
    }

    @Test
    @SuppressWarnings("unchecked")
    void theDescriptionNamesEveryKindOfRefusal() throws Exception {
        var schemas = (Map<String, Object>) ((Map<String, Object>) document().get("components")).get("schemas");
        var code = schemas.get("Error");
        for (var step : List.of("properties", "error", "properties", "code")) {
            code = ((Map<String, Object>) code).get(step);
        }
        assertThat((List<String>) ((Map<String, Object>) code).get("enum"))
                .containsExactlyInAnyOrderElementsOf(Arrays.stream(ErrorCode.values()).map(ErrorCode::wire).toList());
    }

    @Test
    void everyAddressDeclaresExactlyOneRuleOfAccess() {
        addresses().forEach((address, handler) -> assertThat(List.of(OpenToAll.class, SignedIn.class,
                RequiresPermission.class, RequiresTeamPermission.class).stream()
                .filter(rule -> handler.getMethodAnnotation(rule) != null).toList()).as(address).hasSize(1));
    }

    /** Opening an address to everyone is a decision: it is written down here as well. */
    @Test
    void onlyTheseAreOpenToAll() {
        var open = addresses().entrySet().stream()
                .filter(entry -> entry.getValue().getMethodAnnotation(OpenToAll.class) != null)
                .map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet());
        var expected = new TreeSet<>(Set.of(
                "GET /healthz", "GET /readyz", "GET /api/v1/openapi.yaml", "POST /api/v1/errors",
                "GET /api/v1/auth/oauth/{provider}/start", "GET /api/v1/auth/oauth/{provider}/callback",
                "POST /api/v1/auth/oauth/{provider}/callback"));
        for (var path : List.of("config", "registration", "link", "mfa")) {
            expected.add("GET /api/v1/auth/" + path);
        }
        for (var path : List.of("register", "login", "refresh", "logout", "email/check", "email/verify",
                "verification/resend", "password/forgot", "password/check", "password/reset", "otp/request",
                "otp/verify", "registration", "mfa/verify", "mfa/passkey", "mfa/passkey/options", "passkey",
                "passkey/options")) {
            expected.add("POST /api/v1/auth/" + path);
        }
        // Whoever holds an invitation's link may look at it, decline it, or join with it.
        for (var path : List.of("check", "reject", "register")) {
            expected.add("POST /api/v1/team-invitations/" + path);
        }
        expected.add("POST /api/v1/auth/invitations/check");
        expected.add("POST /api/v1/auth/invitations/accept");
        // Which features are on, and the screens' wording: a sign-in screen needs both.
        expected.add("GET /api/v1/features");
        expected.add("GET /api/v1/i18n/languages");
        expected.add("GET /api/v1/i18n/{platform}/{language}");
        if (builtWith("maintenance")) {
            expected.add("GET /api/v1/maintenance");
        }
        // Ending a view of an account asks nothing about who is looking.
        expected.add("POST /api/v1/support/end");
        if (builtWith("billing")) {
            // A payment provider's news, which is signed.
            expected.add("POST /api/v1/billing/{provider}/callback");
        }
        assertThat(new TreeSet<>(open)).isEqualTo(expected);
    }
}
