package com.dragonsoftworks.javablaze.index;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/** What the index read of the tree, kept to tell whether the tree has changed since. */
final class Freshness {

    /** The size and time of a file or folder; {@link #GONE} when there is none. */
    private record Stat(long size, FileTime time) {
        static final Stat GONE = new Stat(-1, FileTime.fromMillis(-1));

        static Stat of(Path p) {
            try {
                BasicFileAttributes a = Files.readAttributes(p, BasicFileAttributes.class);
                return new Stat(a.size(), a.lastModifiedTime());
            } catch (IOException e) {
                return GONE;
            }
        }

        Stat settled() {
            return new Stat(size, Freshness.settled(time));
        }
    }

    /** What is known of one listed file: its stat and the hash of its content. */
    private record Rec(Stat stat, String hash) {}

    /** Above the step in which file systems count time. */
    private static final long STEP_MILLIS = 20;

    /** Equal to no time a file has. */
    private static final FileTime UNSETTLED = FileTime.fromMillis(-2);

    private final Path root;
    private final Map<String, Rec> records = new ConcurrentHashMap<>();

    /** Every folder the listing entered, with its time before its entries were read. */
    private Map<String, FileTime> folders;

    Freshness(Path root, Map<String, FileTime> folders) {
        this.root = Objects.requireNonNull(root);
        this.folders = Objects.requireNonNull(folders);
    }

    /**
     * The time to remember for what is read next: a later change within the same step would leave
     * the time as it is, so a time that recent is not trusted and the next check looks again.
     */
    static FileTime settled(FileTime time) {
        return time.toMillis() < System.currentTimeMillis() - STEP_MILLIS ? time : UNSETTLED;
    }

    private static String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The bytes of a file, recorded; an unreadable one is recorded as empty and thrown. */
    byte[] read(String rel) throws IOException {
        Path p = root.resolve(rel);
        // stat before the read: a change during the read shows at the next check
        Stat stat = Stat.of(p).settled();
        try {
            byte[] bytes = Files.readAllBytes(p);
            records.put(rel, new Rec(stat, hash(bytes)));
            return bytes;
        } catch (IOException e) {
            records.put(rel, new Rec(stat, ""));
            throw e;
        }
    }

    /**
     * Takes over what an earlier check knew of a file; false when it did not know the file or the
     * content has changed since.
     */
    boolean keep(String rel, Freshness earlier) {
        Rec old = earlier.records.get(rel);
        if (old == null || earlier.fileChanged(rel, old)) {
            return false;
        }
        records.put(rel, earlier.records.get(rel));
        return true;
    }

    /**
     * Whether the tree differs from what was read. Per call: stat each held file (a size or time
     * difference is confirmed by hash; a touch with the same content is no change) and each folder
     * entered (its time moves when an entry is added or removed). Only a folder difference relists;
     * nothing else walks the tree.
     */
    boolean changed() throws IOException {
        for (Map.Entry<String, Rec> e : records.entrySet()) {
            if (fileChanged(e.getKey(), e.getValue())) {
                return true;
            }
        }
        if (!folderMoved()) {
            return false;
        }
        Sources.Listing now = Sources.list(root);
        if (!now.files().equals(records.keySet())) {
            return true;
        }
        folders = now.folders();
        return false;
    }

    /** Unreadable now: compared as empty, so a file that was readable counts as changed. */
    private static String hashOrEmpty(Path p) {
        try {
            return hash(Files.readAllBytes(p));
        } catch (IOException e) {
            return "";
        }
    }

    private boolean fileChanged(String rel, Rec old) {
        Path p = root.resolve(rel);
        Stat stat = Stat.of(p);
        if (stat.equals(old.stat())) {
            return false;
        }
        Stat settled = stat.settled();
        if (!hashOrEmpty(p).equals(old.hash())) {
            return true;
        }
        records.put(rel, new Rec(settled, old.hash()));
        return false;
    }

    private boolean folderMoved() {
        return folders.entrySet().stream()
                .anyMatch(e -> !Stat.of(root.resolve(e.getKey())).time().equals(e.getValue()));
    }
}
