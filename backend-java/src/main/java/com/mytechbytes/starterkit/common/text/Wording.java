package com.mytechbytes.starterkit.common.text;

import java.util.List;
import java.util.Optional;

/**
 * What administrators have changed of the wording, and the languages they offer. The translations module answers it;
 * without an answer the shipped wording stands.
 */
public interface Wording {

    /** The server's sentence as an administrator worded it, if one did. */
    Optional<String> changed(String language, String english);

    /** The codes of the languages people may choose, English first. */
    List<String> offered();
}
