package com.dragonsoftworks.javablaze.golden;

import com.dragonsoftworks.javablaze.index.SourceIndex;
import com.dragonsoftworks.javablaze.verbs.Grammar;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

/** Test helper: a fixture project copied to a temp folder and indexed once; close deletes it. */
record FixtureProject(Path root, Grammar grammar) implements AutoCloseable {

    private static final String JAVA_SUFFIX = ".java.txt";

    /** Copies fixtures/NAME (sources stored as .java.txt so no tool lints them) and indexes it. */
    static FixtureProject open(String name) throws Exception {
        Path source = Path.of(FixtureProject.class.getResource("/fixtures/" + name).toURI());
        Path root = Files.createTempDirectory("javablaze-fixture-").toRealPath();
        boolean opened = false;
        try {
            copy(source, root);
            FixtureProject project =
                    new FixtureProject(root, new Grammar(SourceIndex.build(root, 2)));
            opened = true;
            return project;
        } finally {
            if (!opened) {
                delete(root);
            }
        }
    }

    private static void copy(Path from, Path to) throws IOException {
        try (Stream<Path> files = Files.walk(from)) {
            for (Path p : (Iterable<Path>) files.sorted()::iterator) {
                String rel = from.relativize(p).toString();
                if (Files.isDirectory(p)) {
                    Files.createDirectories(to.resolve(rel));
                    continue;
                }
                String target =
                        rel.endsWith(JAVA_SUFFIX)
                                ? rel.substring(0, rel.length() - ".txt".length())
                                : rel;
                Files.copy(p, to.resolve(target));
            }
        }
    }

    @Override
    public void close() {
        delete(root);
    }

    private static void delete(Path dir) {
        try (Stream<Path> files = Files.walk(dir)) {
            files.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
