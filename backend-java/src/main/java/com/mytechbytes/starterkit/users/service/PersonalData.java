package com.mytechbytes.starterkit.users.service;

import java.util.UUID;

/**
 * One part of a person's data, as a module knows it, for the copy a person may download. Each module that keeps
 * something about people offers one. Nothing secret, such as a hash or a key, is in it.
 */
public interface PersonalData {

    /** The name of the part in the copy. */
    String section();

    Object of(UUID userId);
}
