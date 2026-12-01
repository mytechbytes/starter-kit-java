package com.mytechbytes.starterkit.admin.service;

/** A module's part of the administrators' dashboard. */
public interface DashboardPart {

    /** Its name in the answer. */
    String key();

    /** The permission one must hold to see it. */
    String needs();

    /** The part, or null where there is nothing to show, as while the module is switched off. */
    Object read();
}
