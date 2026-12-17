package com.dragonsoftworks.javablaze.verbs;

import java.nio.file.Files;
import java.nio.file.Path;

/** Test helper: writes a source or config file under a project root. */
final class Fixtures {

    private Fixtures() {}

    static void write(Path root, String rel, String text) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }
}
