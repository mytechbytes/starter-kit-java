package com.mytechbytes.starterkit.command;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.function.Function;

import com.mytechbytes.starterkit.common.crypto.Reencryption;
import com.mytechbytes.starterkit.config.Settings;
import com.mytechbytes.starterkit.files.service.FileMoves;
import com.mytechbytes.starterkit.integration.storage.LocalFileStore;
import com.mytechbytes.starterkit.integration.storage.S3FileStore;

/** What whoever runs the server does to what it keeps. */
public final class Upkeep {

    private Upkeep() {
    }

    /** Moves everything stored encrypted to the first key. It ends with an error if a value opens with no key. */
    public static int reencrypt(List<Reencryption> modules, PrintStream out) {
        var unreadable = 0;
        for (var module : modules) {
            for (var moved : module.reencrypt()) {
                out.println(moved.what() + ": " + moved.moved() + " moved to the new key");
                for (var record : moved.unreadable()) {
                    out.println(moved.what() + ": no key opens the record of " + record);
                    unreadable++;
                }
            }
        }
        if (unreadable > 0) {
            out.println("error: " + unreadable + " values open with none of the keys; keep the old keys");
            return 1;
        }
        return 0;
    }

    /**
     * Copies every file between the folder and the bucket, in the direction given, whichever of the two the server uses
     * now. Nothing is removed. The bucket's settings must be set, STORAGE_DRIVER or not.
     */
    public static int copyFiles(String[] arguments, Function<String, String> variable, FileMoves files,
            PrintStream out) throws IOException {
        if (!wanted(arguments)) {
            out.println("usage: copy-files to-bucket|to-folder");
            return 2;
        }
        var storage = Settings.load(name -> name.equals("STORAGE_DRIVER") ? "s3" : variable.apply(name)).storage();
        var folder = new LocalFileStore(Path.of(storage.path()));
        var bucket = new S3FileStore(storage.s3(), Clock.systemUTC());
        var toBucket = arguments[0].equals("to-bucket");
        // A bucket that cannot be reached is said at once, and not taken for one that is empty.
        bucket.check();
        var done = toBucket ? files.copy(folder, bucket) : files.copy(bucket, folder);
        out.println(done.copied() + " files copied, " + done.already() + " there already");
        done.missing().forEach(key -> out.println("missing from both: " + key));
        if (!done.missing().isEmpty()) {
            out.println("error: " + done.missing().size() + " files are in neither place");
            return 1;
        }
        return 0;
    }

    /** Whether the command was asked for in a way it understands, before anything is started for it. */
    public static boolean wanted(String[] arguments) {
        return arguments.length == 1 && (arguments[0].equals("to-bucket") || arguments[0].equals("to-folder"));
    }
}
