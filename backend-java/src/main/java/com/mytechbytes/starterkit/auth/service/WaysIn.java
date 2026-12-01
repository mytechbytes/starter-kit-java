package com.mytechbytes.starterkit.auth.service;

import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.users.dto.Account;
import org.springframework.stereotype.Component;

/** The ways an account can be signed in to as things stand: one of them must remain. */
@Component
class WaysIn {

    static final String PASSWORD = "password";
    static final String PHONE = "phone";
    static final String PASSKEY = "passkey:";

    private final Passwords passwords;
    private final PhoneService phones;
    private final Identities identities;
    private final ProviderService providers;
    private final PasskeyStore passkeys;

    WaysIn(Passwords passwords, PhoneService phones, Identities identities, ProviderService providers,
            PasskeyStore passkeys) {
        this.passwords = passwords;
        this.phones = phones;
        this.identities = identities;
        this.providers = providers;
        this.passkeys = passkeys;
    }

    /**
     * Refuses to take away the only way in. {@code without} names what is to go: "password", "phone", a provider's
     * name, or "passkey:" and its id.
     */
    void keepOne(Account account, String without) {
        var ways = 0;
        if (passwords.has(account.id()) && account.email() != null && !without.equals(PASSWORD)) {
            ways++;
        }
        if (account.phone() != null && phones.available() && !without.equals(PHONE)) {
            ways++;
        }
        var offered = providers.offered();
        ways += (int) identities.list(account.id()).stream()
                .filter(c -> !c.provider().equals(without) && offered.contains(c.provider())).count();
        if (passkeys.usable()) {
            ways += (int) passkeys.of(account.id()).stream()
                    .filter(p -> !without.equals(PASSKEY + p.id())).count();
        }
        if (ways == 0) {
            throw ApiException.of(ErrorCode.CONFLICT, Message.ONLY_WAY_IN);
        }
    }
}
