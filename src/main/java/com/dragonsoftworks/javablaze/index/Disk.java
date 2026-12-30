package com.dragonsoftworks.javablaze.index;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

/** What stands on the disk under the project root, read by the index or not. */
public record Disk(Path root) {

    /** The real path of a file or folder under the root, links followed, or null. */
    public Path real(String path) {
        if (path.isBlank() || path.indexOf('\0') >= 0) {
            return null;
        }
        try {
            Path rootReal = root.toRealPath();
            Path file = root.resolve(path).normalize().toRealPath();
            return file.startsWith(rootReal) && !file.equals(rootReal) ? file : null;
        } catch (IOException | InvalidPathException e) {
            return null;
        }
    }

    /** Whether a path relative to the root names a file or folder under it. */
    public boolean has(String path) {
        return real(path) != null;
    }

    /** Whether a path relative to the root is a file that stands under it, links followed. */
    public boolean hasFile(String path) {
        Path file = real(path);
        return file != null && Files.isRegularFile(file);
    }
}
