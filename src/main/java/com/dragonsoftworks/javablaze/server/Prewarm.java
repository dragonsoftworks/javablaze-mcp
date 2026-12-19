package com.dragonsoftworks.javablaze.server;

import io.modelcontextprotocol.spec.McpSchema;

import java.io.IOException;
import java.net.URI;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Chooses the root the MCP server warms: the explicit folder, else the client's roots, else the
 * working directory. A root with no Java sources is skipped; only the first is warmed, because the
 * process holds one index.
 */
final class Prewarm {

    private static final int MAX_ROOTS = 1;
    private static final int MAX_DEPTH = 16;
    private static final int MAX_VISITED = 5000;

    private final Consumer<Path> warm;
    private final Set<Path> warmed = new LinkedHashSet<>();
    private Path first;

    /** The warm runs off the request thread. */
    Prewarm(Session session) {
        this(root -> {
            Thread t = new Thread(() -> session.warm(root), "javablaze-warm");
            t.setDaemon(true);
            t.start();
        });
    }

    Prewarm(Consumer<Path> warm) {
        this.warm = warm;
    }

    /** The folder the user named is warmed whatever it holds. */
    synchronized void explicit(Path dir) {
        first = dir;
        start(dir);
    }

    /** The client's roots, from roots/list or a roots-changed notification. */
    synchronized void roots(List<McpSchema.Root> roots) {
        for (McpSchema.Root r : roots) {
            Path p = toPath(r.uri());
            if (p != null && !warmed.contains(p) && hasJava(p) && start(p) && first == null) {
                first = p;
            }
        }
    }

    /** No root reached the server; the working directory, if it holds Java. */
    synchronized void fallback(Path cwd) {
        if (warmed.isEmpty() && hasJava(cwd) && start(cwd)) {
            first = cwd;
        }
    }

    /** The root an ask without a {@code root} argument uses; null before any root is known. */
    synchronized Path defaultRoot() {
        return first;
    }

    private boolean start(Path p) {
        if (warmed.size() >= MAX_ROOTS || !warmed.add(p)) {
            return false;
        }
        warm.accept(p);
        return true;
    }

    private static Path toPath(String uri) {
        try {
            URI u = URI.create(uri);
            return "file".equals(u.getScheme()) ? Paths.get(u).toAbsolutePath().normalize() : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** True when a bounded walk finds a {@code .java} file; hidden folders are not entered. */
    static boolean hasJava(Path dir) {
        boolean[] found = {false};
        int[] visited = {0};
        try {
            Files.walkFileTree(
                    dir,
                    Set.of(),
                    MAX_DEPTH,
                    new SimpleFileVisitor<>() {
                        @Override
                        public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes a) {
                            Path name = d.getFileName();
                            boolean hidden =
                                    !d.equals(dir)
                                            && name != null
                                            && name.toString().startsWith(".");
                            return hidden ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                        }

                        @Override
                        public FileVisitResult visitFile(Path f, BasicFileAttributes a) {
                            found[0] = f.toString().endsWith(".java");
                            visited[0]++;
                            boolean stop = found[0] || visited[0] > MAX_VISITED;
                            return stop ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
                        }

                        @Override
                        public FileVisitResult visitFileFailed(Path f, IOException e) {
                            return FileVisitResult.CONTINUE;
                        }
                    });
        } catch (IOException e) {
            return false;
        }
        return found[0];
    }

    /** The warmed roots, in order; for tests. */
    synchronized List<Path> warmed() {
        return new ArrayList<>(warmed);
    }
}
