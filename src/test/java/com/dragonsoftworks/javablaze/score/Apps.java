package com.dragonsoftworks.javablaze.score;

import io.modelcontextprotocol.json.McpJsonDefaults;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The pinned apps of {@code corpus/apps.json}, checked out into a cache that keeps the newest few.
 */
record Apps(Path pins, Path cache) {

    static final int KEEP = 8;
    private static final String DONE = ".done";

    /**
     * An app of the pins file: a remote at a commit, or a local folder as its source. Generated
     * names what only a build of the app makes.
     */
    private record Pin(
            String name,
            @Nullable String remote,
            @Nullable String commit,
            @Nullable String source,
            @Nullable List<String> generated) {}

    private static List<Pin> read(Path pins) throws IOException {
        return List.of(McpJsonDefaults.getMapper().readValue(Files.readString(pins), Pin[].class));
    }

    /** Names of all apps in the pins file. */
    static List<String> names(Path pins) throws IOException {
        return read(pins).stream().map(Pin::name).toList();
    }

    /** What the app's build makes and its checkout lacks: an app without it is not built. */
    static List<String> unbuilt(Path pins, String app, Path checkout) throws IOException {
        return read(pins).stream()
                .filter(p -> app.equals(p.name()) && p.generated() != null)
                .flatMap(p -> p.generated().stream())
                .filter(g -> !Files.exists(checkout.resolve(g)))
                .toList();
    }

    /** The checkout of the app at its pin; empty when the app is not pinned or the fetch fails. */
    Optional<Path> checkout(String app) throws IOException, InterruptedException {
        for (Pin pin : read(pins)) {
            if (app.equals(pin.name())) {
                // a local app: a folder as it is, no pin, no clone
                return pin.source() == null
                        ? fetch(pin)
                        : Optional.of(Paths.get(pin.source())).filter(Files::isDirectory);
            }
        }
        return Optional.empty();
    }

    private Optional<Path> fetch(Pin pin) throws IOException, InterruptedException {
        Files.createDirectories(cache);
        Path dir = cache.resolve(pin.name() + "-" + pin.commit().substring(0, 12));
        clean(dir);
        if (Files.exists(dir.resolve(DONE))) {
            // a use keeps it among the newest
            dir.toFile().setLastModified(System.currentTimeMillis());
            return Optional.of(dir);
        }
        boolean ok =
                git(cache, "init", "-q", dir.toString())
                        && git(dir, "fetch", "-q", "--depth", "1", pin.remote(), pin.commit())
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
