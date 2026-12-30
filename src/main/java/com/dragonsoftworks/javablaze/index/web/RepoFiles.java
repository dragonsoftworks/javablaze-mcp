package com.dragonsoftworks.javablaze.index.web;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

/** Reads files and joins folders by their repo-relative path. */
public final class RepoFiles {

    private RepoFiles() {}

    /**
     * The text of a source file, without the byte order mark: neither the Java nor the web parser
     * reads past one. Bytes that are not UTF-8 are an error.
     */
    public static String decode(byte[] bytes) throws CharacterCodingException {
        String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        return text.startsWith("\uFEFF") ? text.substring(1) : text;
    }

    /** The text of a file, or null when it cannot be read (gone, not UTF-8, not a legal path). */
    public static @Nullable String read(Path root, String file) {
        try {
            return decode(Files.readAllBytes(root.resolve(file)));
        } catch (IOException | InvalidPathException e) {
            return null;
        }
    }

    /** The folder of a file, "" for the root. */
    static String dir(String file) {
        int slash = file.lastIndexOf('/');
        return slash < 0 ? "" : file.substring(0, slash);
    }

    /** A file of a folder, where "" is the root. */
    static String in(String dir, String name) {
        return dir.isEmpty() ? name : dir + "/" + name;
    }

    /** A normalised repo-relative path, or null when it leaves the root. */
    static @Nullable String join(String dir, String rel) {
        Path p = Path.of(dir.isEmpty() ? "." : dir).resolve(rel).normalize();
        String s = p.toString().replace('\\', '/');
        if (s.startsWith("..")) {
            return null;
        }
        return ".".equals(s) ? "" : s;
    }
}
