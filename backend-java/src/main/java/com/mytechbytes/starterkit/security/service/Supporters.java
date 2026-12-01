package com.mytechbytes.starterkit.security.service;

import java.util.UUID;

/** Says whether a person may still look at another's account. The administration module answers it. */
public interface Supporters {

    boolean mayView(UUID viewerId, UUID userId);
}
