package com.mytechbytes.starterkit.integration.storage;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import java.util.OptionalLong;

/** Files in a folder of this machine, made when first needed. */
public class LocalFileStore implements FileStore {

    private final Path folder;

    public LocalFileStore(Path folder) {
        this.folder = folder.toAbsolutePath().normalize();
    }

    private Path path(String key) {
        return folder.resolve(FileStore.checked(key));
    }

    @Override
    public void put(String key, byte[] data) throws IOException {
        var target = path(key);
        Files.createDirectories(target.getParent());
        var temporary = Files.createTempFile(target.getParent(), ".new-", null);
        try {
            Files.write(temporary, data);
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary); // nothing there once moved
        }
    }

    @Override
    public Optional<byte[]> read(String key) throws IOException {
        try {
            return Optional.of(Files.readAllBytes(path(key)));
        } catch (NoSuchFileException e) {
            return Optional.empty();
        }
    }

    @Override
    public OptionalLong size(String key) throws IOException {
        try {
            return OptionalLong.of(Files.size(path(key)));
        } catch (NoSuchFileException e) {
            return OptionalLong.empty();
        }
    }

    @Override
    public void delete(String key) throws IOException {
        Files.deleteIfExists(path(key));
    }

    @Override
    public void check() throws IOException {
        Files.createDirectories(folder);
        Files.delete(Files.createTempFile(folder, ".ready-", null));
    }
}
