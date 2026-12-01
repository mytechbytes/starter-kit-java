package com.mytechbytes.starterkit.files.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.files.dto.FileContent;
import com.mytechbytes.starterkit.files.dto.FileRecord;
import com.mytechbytes.starterkit.files.entity.StoredFile;
import com.mytechbytes.starterkit.files.repository.StoredFileRepository;
import com.mytechbytes.starterkit.integration.storage.FileStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Keeps uploaded files. It checks no permission: {@link FileViewer} and the callers decide who may. */
@Service
@Transactional
public class FileService {

    private static final Logger LOG = LoggerFactory.getLogger(FileService.class);
    public static final String AVATAR = "avatar";
    public static final String TEAM_LOGO = "team_logo";

    private final StoredFileRepository files;
    private final FileStore store;

    FileService(StoredFileRepository files, FileStore store) {
        this.files = files;
        this.store = store;
    }

    /**
     * Stores a person's file. {@code extension} is such as ".jpg". Should the transaction be undone, the bytes are
     * removed again.
     */
    public UUID save(UUID owner, String kind, String contentType, String extension, byte[] data) {
        return save(owner, null, kind, contentType, extension, data);
    }

    /** Stores a team's file, on the same terms as a person's. */
    public UUID saveForTeam(UUID team, String kind, String contentType, String extension, byte[] data) {
        return save(null, team, kind, contentType, extension, data);
    }

    private UUID save(UUID owner, UUID team, String kind, String contentType, String extension, byte[] data) {
        // A random name: it tells nothing of whose it is.
        var key = kind + "/" + UUID.randomUUID() + extension;
        try {
            store.put(key, data);
        } catch (IOException e) {
            throw new UncheckedIOException("the file could not be stored", e);
        }
        after(false, () -> discard(key));
        var id = Ids.next();
        files.saveAndFlush(new StoredFile(id, owner, team, kind, key, contentType, data.length));
        return id;
    }

    /** The bytes a team's files take, leaving one out if named. */
    @Transactional(readOnly = true)
    public long teamBytes(UUID team, UUID except) {
        return files.bytesOfTeam(team, except == null ? new UUID(0, 0) : except);
    }

    /** Removes a file. Its bytes go once the change is committed. Removing what is gone succeeds. */
    public void delete(UUID id) {
        files.findById(id).ifPresent(file -> {
            files.delete(file);
            after(true, () -> discard(file.storageKey()));
        });
    }

    /** Runs something once the transaction has ended: committed, or undone. */
    private static void after(boolean committed, Runnable what) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == (committed ? STATUS_COMMITTED : STATUS_ROLLED_BACK)) {
                    what.run();
                }
            }
        });
    }

    private void discard(String key) {
        try {
            store.delete(key);
        } catch (IOException e) {
            LOG.warn("file left in storage: {} ({})", key, e.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public Optional<FileRecord> find(UUID id) {
        return files.findById(id).map(file -> new FileRecord(file.id(), file.ownerUserId(), file.teamId(),
                file.storageKey(), file.contentType()));
    }

    public Optional<FileContent> content(FileRecord file) {
        try {
            return store.read(file.storageKey()).map(data -> new FileContent(file.contentType(), data));
        } catch (IOException e) {
            throw new UncheckedIOException("the file could not be read", e);
        }
    }
}
