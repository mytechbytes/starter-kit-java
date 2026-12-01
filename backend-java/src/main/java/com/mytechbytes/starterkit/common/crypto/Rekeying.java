package com.mytechbytes.starterkit.common.crypto;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Walks through the encrypted values of one table, a page at a time, and writes those under another key anew. */
@Component
public class Rekeying {

    private static final int AT_A_TIME = 500;

    private final SecretBox box;
    private final TransactionTemplate transaction;

    Rekeying(SecretBox box, TransactionTemplate transaction) {
        this.box = box;
        this.transaction = transaction;
    }

    /** One stored value: the record's id, the value, and what binds it to its record. */
    public record Stored(UUID id, byte[] value, byte[] context) {
    }

    /**
     * {@code page} gives the records after an id, in the order of their ids; {@code write} stores a value in place of
     * the one read, if that is still there.
     */
    public Reencryption.Moved move(String what, Function<UUID, List<Stored>> page,
            BiConsumer<Stored, byte[]> write) {
        var after = new UUID(0, 0);
        var moved = 0;
        var unreadable = new ArrayList<String>();
        while (true) {
            var from = after;
            var found = transaction.execute(status -> page.apply(from));
            for (var stored : found) {
                try {
                    var next = box.underFirstKey(stored.value(), stored.context());
                    if (next.isPresent()) {
                        transaction.executeWithoutResult(status -> write.accept(stored, next.get()));
                        moved++;
                    }
                } catch (SecretBox.Unreadable e) {
                    unreadable.add(stored.id().toString());
                }
                after = stored.id();
            }
            if (found.size() < AT_A_TIME) {
                return new Reencryption.Moved(what, moved, unreadable);
            }
        }
    }
}
