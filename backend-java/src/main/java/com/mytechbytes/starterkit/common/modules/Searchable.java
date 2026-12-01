package com.mytechbytes.starterkit.common.modules;

import java.util.List;
import java.util.UUID;

/**
 * One more kind of record that can be searched for. Who may find what is decided by search itself, from the two
 * permissions.
 */
public interface Searchable {

    /** The name of its list in the answer. */
    String key();

    /** The permission that finds every record of the kind. */
    String all();

    /** The permission that finds those of the teams where one holds it. */
    String inTeam();

    /** Whether there is anything to find just now. */
    boolean on();

    /** Looks through every record. */
    List<?> everywhere(String words, int most);

    /** Returns nothing outside the teams, of which there is at least one. */
    List<?> among(String words, List<UUID> teams, int most);
}
