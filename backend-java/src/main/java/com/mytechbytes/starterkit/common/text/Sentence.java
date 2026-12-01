package com.mytechbytes.starterkit.common.text;

/**
 * A sentence the server can say to a person: one of the core's, {@link Message}, or of a module's own list. The English
 * is the key under which other languages are looked up.
 */
public interface Sentence {

    String english();
}
