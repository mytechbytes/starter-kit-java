package com.mytechbytes.starterkit.common.crypto;

import java.util.List;

/** What a module keeps encrypted, moved to the first key when the key is changed. */
public interface Reencryption {

    /** What was moved, and what no key opens, by name. */
    record Moved(String what, int moved, List<String> unreadable) {
    }

    List<Moved> reencrypt();
}
