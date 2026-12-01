package com.mytechbytes.starterkit.files.service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import com.mytechbytes.starterkit.files.repository.StoredFileRepository;
import com.mytechbytes.starterkit.integration.storage.FileStore;
import org.springframework.stereotype.Service;

/** Moving every file from one store to another, as when an installation leaves a disk for object storage. */
@Service
public class FileMoves {

    private static final int AT_A_TIME = 500;

    /** What a copy did. missing are the keys of files that are in neither store. */
    public record Copied(int copied, int already, List<String> missing) {
    }

    private final StoredFileRepository files;

    FileMoves(StoredFileRepository files) {
        this.files = files;
    }

    /**
     * Puts every file the application knows of from one store into another, and changes nothing else: the first store
     * keeps its files. A file already whole in the second is left alone, so it can be run again, as after an
     * interruption or to bring over what arrived meanwhile. It stops at the first fault of either store.
     */
    public Copied copy(FileStore from, FileStore to) throws IOException {
        var after = "";
        var copied = 0;
        var already = 0;
        var missing = new ArrayList<String>();
        while (true) {
            var page = files.storedAfter(after, AT_A_TIME);
            for (var row : page) {
                var key = (String) row[0];
                var size = ((Number) row[1]).longValue();
                after = key;
                var there = to.size(key);
                if (there.isPresent() && there.getAsLong() == size) {
                    already++;
                    continue;
                }
                var data = from.read(key);
                if (data.isEmpty()) {
                    missing.add(key);
                    continue;
                }
                // What the application recorded is the measure: a file cut short is not passed on as whole.
                if (data.get().length != size) {
                    throw new IOException(key + " holds " + data.get().length + " bytes, and " + size + " were stored");
                }
                to.put(key, data.get());
                var written = to.size(key);
                if (written.isEmpty() || written.getAsLong() != size) {
                    throw new IOException("the copy of " + key + " is not whole");
                }
                copied++;
            }
            if (page.size() < AT_A_TIME) {
                return new Copied(copied, already, missing);
            }
        }
    }
}
