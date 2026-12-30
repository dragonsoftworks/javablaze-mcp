package com.dragonsoftworks.javablaze.index;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentSkipListMap;

/** What the index read of the tree, kept to tell whether the tree has changed since. */
final class Freshness {

    /** What is known of one listed file: its stat and the hash of its content. */
    private record Rec(long size, long mtime, String hash) {}

    private final Path root;
    private final Map<String, Rec> records = new ConcurrentSkipListMap<>();

    /** Every folder above a listed file, up to the root (""), with its mtime. */
    private final Map<String, Long> dirs = new ConcurrentSkipListMap<>();

    Freshness(Path root) {
        this.root = Objects.requireNonNull(root);
    }

    private static long[] stat(Path p) {
        try {
            BasicFileAttributes a = Files.readAttributes(p, BasicFileAttributes.class);
            return new long[] {a.size(), a.lastModifiedTime().toMillis()};
        } catch (IOException e) {
            return new long[] {-1, -1};
        }
    }

    private static String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Records stat and hash of a file; the bytes it read, or none when unreadable and unwanted. */
    byte[] record(String rel, boolean wantBytes) throws IOException {
        Path p = root.resolve(rel);
        long[] st = stat(p);
        try {
            byte[] bytes = Files.readAllBytes(p);
            records.put(rel, new Rec(st[0], st[1], hash(bytes)));
            return bytes;
        } catch (IOException e) {
            records.put(rel, new Rec(st[0], st[1], ""));
            if (wantBytes) {
                throw e;
            }
            return new byte[0];
        }
    }

    void recordDirs(Sources.Listing listing) {
        Set<String> folders = new TreeSet<>();
        folders.add("");
        for (String rel : names(listing)) {
            for (int i = rel.indexOf('/'); i >= 0; i = rel.indexOf('/', i + 1)) {
                folders.add(rel.substring(0, i));
            }
        }
        dirs.clear();
        for (String d : folders) {
            dirs.put(d, stat(root.resolve(d))[1]);
        }
    }

    private static Set<String> names(Sources.Listing listing) {
        Set<String> names = new TreeSet<>(listing.sources());
        names.addAll(listing.configs());
        names.addAll(listing.web());
        names.addAll(listing.webTests());
        return names;
    }

    /**
     * Whether the tree differs from what was read. Per call: stat each held file (a size or mtime
     * difference is confirmed by hash; a touch with the same content is no change) and each folder
     * above one (its mtime moves when an entry is added or removed). Only a folder difference
     * relists; nothing else walks the tree.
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
        if (!names(now).equals(records.keySet())) {
            return true;
        }
        recordDirs(now);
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
        long[] st = stat(p);
        if (st[0] == old.size() && st[1] == old.mtime()) {
            return false;
        }
        String h = hashOrEmpty(p);
        if (!h.equals(old.hash())) {
            return true;
        }
        records.put(rel, new Rec(st[0], st[1], h));
        return false;
    }

    private boolean folderMoved() {
        for (Map.Entry<String, Long> e : dirs.entrySet()) {
            if (stat(root.resolve(e.getKey()))[1] != e.getValue()) {
                return true;
            }
        }
        return false;
    }
}
