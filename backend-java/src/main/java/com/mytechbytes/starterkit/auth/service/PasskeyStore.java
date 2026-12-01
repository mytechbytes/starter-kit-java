package com.mytechbytes.starterkit.auth.service;

import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.auth.entity.UserPasskey;
import com.mytechbytes.starterkit.auth.repository.UserPasskeyRepository;
import com.mytechbytes.starterkit.features.service.FeatureFlags;
import com.mytechbytes.starterkit.integration.passkey.PasskeyCeremonies;
import org.springframework.stereotype.Component;

/** The passkeys accounts hold, and whether they can be used now. */
@Component
class PasskeyStore {

    private final UserPasskeyRepository passkeys;
    private final PasskeyCeremonies ceremonies;
    private final FeatureFlags features;

    PasskeyStore(UserPasskeyRepository passkeys, PasskeyCeremonies ceremonies, FeatureFlags features) {
        this.passkeys = passkeys;
        this.ceremonies = ceremonies;
        this.features = features;
    }

    /** The application's address allows passkeys, and nobody has switched them off. */
    boolean usable() {
        return ceremonies.available() && features.enabled(FeatureFlags.PASSKEY_SIGN_IN);
    }

    List<UserPasskey> of(UUID userId) {
        return passkeys.of(userId);
    }
}
