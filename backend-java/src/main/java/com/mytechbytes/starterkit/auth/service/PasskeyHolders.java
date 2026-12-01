package com.mytechbytes.starterkit.auth.service;

import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Says, for another module, whether someone has a passkey. */
@Component
public class PasskeyHolders {

    private final PasskeyStore passkeys;

    PasskeyHolders(PasskeyStore passkeys) {
        this.passkeys = passkeys;
    }

    @Transactional(readOnly = true)
    public boolean has(UUID userId) {
        return !passkeys.of(userId).isEmpty();
    }
}
