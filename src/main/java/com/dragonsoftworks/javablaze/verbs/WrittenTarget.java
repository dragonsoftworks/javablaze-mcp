package com.dragonsoftworks.javablaze.verbs;

import java.nio.file.Path;

/** A target as written, turned into the form the verbs read. */
record WrittenTarget(Lookup lookup) {

    /** A path from the disk root or with {@code ./} in front reads as one from the project root. */
    String read(String target) {
        return fromRoot(target.strip());
    }

    private String fromRoot(String target) {
        String root = Path.of(lookup.index.root).toAbsolutePath().normalize() + "/";
        String path = target.startsWith(root) ? target.substring(root.length()) : target;
        while (path.startsWith("./")) {
            path = path.substring(2);
        }
        return path;
    }
}
