package com.dragonsoftworks.javablaze.score;

import io.modelcontextprotocol.json.McpJsonDefaults;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The pinned apps of {@code corpus/apps.json}, checked out into a cache that keeps the newest few.
 */
record Apps(Path pins, Path cache) {

    static final int KEEP = 8;
    private static final String DONE = ".done";

    /** Names of all apps in the pins file. */
    @SuppressWarnings("unchecked")
    static List<String> names(Path pins) throws IOException {
        List<Map<String, String>> all =
                McpJsonDefaults.getMapper().readValue(Files.readString(pins), List.class);
        return all.stream().map(p -> p.get("name")).toList();
    }

    /** The checkout of the app at its pin; empty when the app is not pinned or the fetch fails. */
    @SuppressWarnings("unchecked")
    Optional<Path> checkout(String app) throws IOException, InterruptedException {
        List<Map<String, String>> all =
                McpJsonDefaults.getMapper().readValue(Files.readString(pins), List.class);
        Optional<Map<String, String>> pin =
                all.stream().filter(p -> app.equals(p.get("name"))).findFirst();
        if (pin.isEmpty()) {
            return Optional.empty();
        }
        String local = pin.get().get("source");
        if (local != null) {
            // a local app: a folder as it is, no pin, no clone
            Path folder = Paths.get(local);
            return Optional.of(folder).filter(Files::isDirectory);
        }
        Files.createDirectories(cache);
        Path dir = cache.resolve(app + "-" + pin.get().get("commit").substring(0, 12));
        clean(dir);
        if (Files.exists(dir.resolve(DONE))) {
            // a use keeps it among the newest
            dir.toFile().setLastModified(System.currentTimeMillis());
            return Optional.of(dir);
        }
        boolean ok =
                git(cache, "init", "-q", dir.toString())
                        && git(
                                dir,
                                "fetch",
                                "-q",
                                "--depth",
                                "1",
                                pin.get().get("remote"),
                                pin.get().get("commit"))
                        && git(dir, "checkout", "-q", "FETCH_HEAD");
        if (!ok) {
            delete(dir);
            return Optional.empty();
        }
        Files.createFile(dir.resolve(DONE));
        return Optional.of(dir);
    }

    /**
     * Leftovers of failed runs go; of the finished ones but {@code used} the newest KEEP - 1 stay,
     * so with {@code used} the cache holds KEEP. Equal times break by name.
     */
    private void clean(Path used) throws IOException {
        List<Path> dirs;
        try (Stream<Path> all = Files.list(cache)) {
            dirs = all.filter(Files::isDirectory).toList();
        }
        dirs.stream()
                .filter(d -> !d.equals(used) && !Files.exists(d.resolve(DONE)))
                .forEach(Apps::delete);
        dirs.stream()
                .filter(d -> !d.equals(used) && Files.exists(d.resolve(DONE)))
                .sorted(
                        Comparator.comparingLong((Path d) -> d.toFile().lastModified())
                                .reversed()
                                .thenComparing(Path::getFileName))
                .skip(KEEP - 1)
                .forEach(Apps::delete);
    }

    private static boolean git(Path in, String... args) throws IOException, InterruptedException {
        List<String> cmd = Stream.concat(Stream.of("git"), Stream.of(args)).toList();
        return new ProcessBuilder(cmd)
                        .directory(in.toFile())
                        .redirectErrorStream(true)
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .start()
                        .waitFor()
                == 0;
    }

    static void delete(Path dir) {
        try (Stream<Path> all = Files.walk(dir)) {
            all.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
