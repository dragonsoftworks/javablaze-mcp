package com.dragonsoftworks.javablaze.index;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** What stands on the disk under the project root, read by the index or not. */
public record Disk(Path root) {

    /** Whether a path relative to the root names a file or folder. */
    public boolean has(String path) {
        if (path.isBlank() || path.indexOf('\0') >= 0) {
            return false;
        }
        Path file = root.resolve(path).normalize();
        return file.startsWith(root) && !file.equals(root) && Files.exists(file);
    }

    /** Whether a path relative to the root is a file that stands under it, links followed. */
    public boolean hasFile(String path) {
        if (!has(path)) {
            return false;
        }
        try {
            Path file = root.resolve(path).toRealPath();
            return file.startsWith(root.toRealPath()) && Files.isRegularFile(file);
        } catch (IOException e) {
            return false;
        }
    }
}
