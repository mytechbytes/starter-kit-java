package com.mytechbytes.starterkit.integration.storage;

import java.io.IOException;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.regex.Pattern;

/** Keeps uploaded files by key. Several instances of the server need a bucket, or a folder they share. */
public interface FileStore {

    /** Keys are made by the application, such as "avatar/0199….jpg"; nothing that could leave the folder passes. */
    Pattern KEY = Pattern.compile("[a-z_]+/[a-z0-9-]+\\.[a-z]+");

    static String checked(String key) {
        if (!KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("not a storage key");
        }
        return key;
    }

    /** A file appears whole or not at all. */
    void put(String key, byte[] data) throws IOException;

    /** Nothing for a key with nothing under it. */
    Optional<byte[]> read(String key) throws IOException;

    /** How many bytes are under a key; nothing for a key with nothing under it. */
    OptionalLong size(String key) throws IOException;

    /** Succeeds if there is nothing to delete. */
    void delete(String key) throws IOException;

    /** Whether the store can be used, for readiness. */
    void check() throws IOException;
}
