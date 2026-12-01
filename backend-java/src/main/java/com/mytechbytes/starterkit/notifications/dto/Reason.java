package com.mytechbytes.starterkit.notifications.dto;

/**
 * Why someone is told something: one of the core's, {@link Event}, or of a module's own list. Each is described, with
 * its wording, in the file of events beside whoever names it.
 */
public interface Reason {

    String key();
}
