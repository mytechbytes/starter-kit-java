package com.mytechbytes.starterkit.integration.oauth;

import java.util.Map;

import com.mytechbytes.starterkit.config.Settings;
import org.springframework.security.oauth2.jwt.Jwt;
import tools.jackson.databind.json.JsonMapper;

public class MicrosoftProvider extends OidcProvider {

    /** The tenant every personal Microsoft account belongs to. */
    private static final String PERSONAL = "9188040d-6c67-4c5b-b112-36a304b66dad";

    private final Settings.MicrosoftClient client;
    private final String address;

    public MicrosoftProvider(Settings.MicrosoftClient client, String address, JsonMapper json) {
        super(address + "/" + client.tenant() + "/v2.0", client.clientId(), json);
        this.client = client;
        this.address = address;
    }

    private String issuerOf(String tenant) {
        return address + "/" + tenant + "/v2.0";
    }

    @Override
    String describedIssuer() {
        return switch (client.tenant()) {
            case "common", "organizations" -> issuerOf("{tenantid}");
            case "consumers" -> issuerOf(PERSONAL);
            default -> issuerOf(client.tenant());
        };
    }

    /** With many tenants, each token names its own, and the issuer must be that tenant's. */
    @Override
    void checkIssuer(Jwt token) {
        var tenant = client.tenant();
        if (!tenant.equals("common") && !tenant.equals("organizations") && !tenant.equals("consumers")) {
            super.checkIssuer(token); // one tenant: its issuer is fixed
            return;
        }
        var named = token.getClaimAsString("tid");
        if (named == null || !named.matches("[0-9a-fA-F-]{36}") || !issuerOf(named).equals(token.getClaimAsString("iss"))) {
            throw new Refused("the token's issuer is not its tenant's");
        }
        if ((tenant.equals("organizations") && named.equals(PERSONAL))
                || (tenant.equals("consumers") && !named.equals(PERSONAL))) {
            throw new Refused("this kind of Microsoft account may not sign in here");
        }
    }

    @Override
    public String key() {
        return "microsoft";
    }

    @Override
    String clientSecret() {
        return client.clientSecret();
    }

    @Override
    String scope() {
        return "openid email profile";
    }

    @Override
    Map<String, String> extra() {
        return Map.of("prompt", "select_account");
    }

    /** A tenant's administrator can put any address in the email claim. It counts only with the domain's proof. */
    @Override
    boolean emailVerified(Jwt token) {
        return isTrue(token.getClaim("xms_edov"));
    }
}
