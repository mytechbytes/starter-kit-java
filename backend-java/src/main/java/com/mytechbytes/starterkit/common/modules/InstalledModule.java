package com.mytechbytes.starterkit.common.modules;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/** An optional module the program is built with (docs/MODULES.md): each declares one, in its own package. */
public interface InstalledModule {

    /** Also what its resources folder and the screens' folder for it are called. */
    String name();

    /** The heading its permissions are listed under; its name where it gives none. */
    default Optional<String> permissionGroup() {
        return Optional.empty();
    }

    /** A feature of its own that administrators switch; it is on until someone switches it off. */
    record Feature(String key, String name, String description) {
    }

    /** The features of its own, shown after the core's. */
    default List<Feature> features() {
        return List.of();
    }

    /** Kinds of record of its own that the audit log is filtered by. */
    default List<String> auditCategories() {
        return List.of();
    }

    /**
     * Addresses of its own that another system posts to from its own site: the check against other sites' requests is
     * left out for them, and they are taken in during maintenance. Each must prove itself, as by a signature.
     */
    default Set<String> fromOutside() {
        return Set.of();
    }

    /** Addresses of its own that answer everyone alike, and so need not know who asks. */
    default Set<String> forAnyone() {
        return Set.of();
    }
}
