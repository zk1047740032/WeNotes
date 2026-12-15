package com.wenotes.app;

import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.concurrent.CancellationException;
import java.util.function.LongSupplier;

/** Private, unpublished copies of fully fetched books. Never used by readers or widgets. */
final class SyncJournal {
    private static final Object LOCK = new Object();
    private final File directory;
    private final long generation;
    private final LongSupplier current;

    SyncJournal(File files, long generation, LongSupplier current) {
        directory = new File(files, "sync-pending");
        this.generation = generation;
        this.current = current;
    }

    private File file(String id) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(id.getBytes(StandardCharsets.UTF_8));
        return new File(directory, generation + "-" + ApkDownloader.hex(digest) + ".json");
    }

    LibrarySnapshot read(String id) {
        synchronized (LOCK) {
            if (generation != current.getAsLong() || !directory.isDirectory()) return null;
            try {
                File target = file(id);
                if (!target.isFile()) return null;
                String text = new String(Files.readAllBytes(target.toPath()), StandardCharsets.UTF_8);
                LibrarySnapshot data = LibrarySnapshot.fromJson(new JSONObject(text));
                if (!data.complete || data.books.size() != 1 || !id.equals(data.books.get(0).id)
                        || data.notes.stream().anyMatch(note -> !id.equals(note.bookId))
                        || data.highlights.stream().anyMatch(mark -> !id.equals(mark.bookId))) return null;
                return data;
            } catch (Exception ignored) {
                // A lost or invalid checkpoint only costs another fetch of this book.
                return null;
            }
        }
    }

    void save(LibrarySnapshot book) throws Exception {
        byte[] data = book.toJson().toString().getBytes(StandardCharsets.UTF_8);
        synchronized (LOCK) {
            if (generation != current.getAsLong()) throw new CancellationException();
            if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("无法保存同步进度");
            File target = file(book.books.get(0).id);
            File temp = new File(directory, "writing.tmp");
            Files.write(temp.toPath(), data);
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        }
    }

    void clear() {
        synchronized (LOCK) {
            if (generation != current.getAsLong()) return;
            File[] saved = directory.listFiles();
            if (saved != null) for (File file : saved) file.delete();
        }
    }
}
