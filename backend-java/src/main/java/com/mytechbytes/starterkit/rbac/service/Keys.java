package com.mytechbytes.starterkit.rbac.service;

import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.common.access.Principal;

/** The API key a request is made with, which narrows what may be done in its maker's name. */
final class Keys {

    private Keys() {
    }

    /** The key, if the question is about the person the request acts as. */
    static Optional<Principal.Key> of(UUID userId) {
        return Principal.current().filter(who -> who.userId().equals(userId)).map(Principal::key);
    }
}
