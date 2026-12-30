package com.dragonsoftworks.javablaze.index.web;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The tsconfig and jsconfig files of a repo: {@code baseUrl} and {@code paths}, with what they
 * extend and reference.
 */
final class TsConfigs {

    private static final List<String> NAMES = List.of("tsconfig.json", "jsconfig.json");

    /** How many configs are followed through {@code extends} and {@code references}. */
    private static final int MAX_DEPTH = 8;

    /** What a config says about import paths; {@code pathsDir} is where its paths table stands. */
    record Config(@Nullable String baseUrl, Map<String, List<String>> paths, String pathsDir) {}

    /** Stands for a folder without a config; told apart by identity. */
    private static final Config NONE = new Config(null, Map.of(), "");

    private final Path root;
    private final Map<String, Config> configs = new ConcurrentHashMap<>();
    private final Map<String, Config> folders = new ConcurrentHashMap<>();

    /**
     * One read from a config down: the files being read, what was read of those a cycle or the
     * depth cap cut short, and how many cuts were met.
     */
    private static final class Walk {
        final Set<String> reading = new HashSet<>();
        final Map<String, Config> cutShort = new HashMap<>();
        int cuts;
    }

    TsConfigs(Path root) {
        this.root = Objects.requireNonNull(root);
    }

    /**
     * The effective config of the nearest folder with one, from a folder up, or null. Where its
     * tsconfig/jsconfig states no paths, a project config beside it ({@code tsconfig.base.json},
     * {@code tsconfig.app.json}) gives them.
     */
    @Nullable Config configFor(String dir) {
        String d = dir;
        while (true) {
            Config here = folders.computeIfAbsent(d, this::inFolder);
            if (here != NONE) {
                return here;
            }
            if (d.isEmpty()) {
                return null;
            }
            d = RepoFiles.dir(d);
        }
    }

    private Config inFolder(String dir) {
        Config main = main(dir);
        if (!main.paths().isEmpty()) {
            return main;
        }
        for (String name : projects(dir)) {
            Config project = load(RepoFiles.in(dir, name), new Walk(), 0);
            if (project != null && !project.paths().isEmpty()) {
                return overlay(main, project);
            }
        }
        return main;
    }

    /** What the tsconfig or jsconfig of a folder says, {@link #NONE} without one. */
    private Config main(String dir) {
        for (String name : NAMES) {
            String candidate = RepoFiles.in(dir, name);
            if (Files.isRegularFile(root.resolve(candidate))) {
                Config read = load(candidate, new Walk(), 0);
                return read == null ? new Config(null, Map.of(), dir) : read;
            }
        }
        return NONE;
    }

    /** The names of the {@code tsconfig.*.json} files of a folder, sorted. */
    private List<String> projects(String dir) {
        List<String> out = new ArrayList<>();
        try (DirectoryStream<Path> files =
                Files.newDirectoryStream(root.resolve(dir), "tsconfig.*.json")) {
            files.forEach(f -> out.add(f.getFileName().toString()));
        } catch (IOException | DirectoryIteratorException e) {
            return List.of();
        }
        out.sort(null);
        return out;
    }

    private @Nullable Config load(String path, Walk walk, int depth) {
        Config known = configs.get(path);
        if (known != null) {
            return known;
        }
        Config partial = walk.cutShort.get(path);
        if (partial != null || walk.reading.contains(path)) {
            walk.cuts++;
            return partial;
        }
        return fresh(path, walk, depth);
    }

    private @Nullable Config fresh(String path, Walk walk, int depth) {
        String text = RepoFiles.read(root, path);
        if (text == null || !(Jsonc.parse(text) instanceof Map<?, ?> top)) {
            return null;
        }
        int before = walk.cuts;
        walk.reading.add(path);
        Config config = read(RepoFiles.dir(path), top, walk, depth);
        walk.reading.remove(path);
        // what was cut short holds for this walk only; where the walk began it is the whole answer
        if (walk.cuts == before || depth == 0) {
            configs.put(path, config);
        } else {
            walk.cutShort.put(path, config);
        }
        return config;
    }

    private Config read(String here, Map<?, ?> top, Walk walk, int depth) {
        Config inherited = inherited(here, top, walk, depth);
        return top.get("compilerOptions") instanceof Map<?, ?> options
                ? overlay(inherited, own(here, options))
                : inherited;
    }

    /** What a config takes from the configs it extends, and from the projects it references. */
    private Config inherited(String here, Map<?, ?> top, Walk walk, int depth) {
        Config inherited = new Config(null, new LinkedHashMap<>(), here);
        if (depth >= MAX_DEPTH) {
            if (top.containsKey("extends") || top.containsKey("references")) {
                walk.cuts++;
            }
            return inherited;
        }
        for (String name : strings(top.get("extends"))) {
            Config parent = parentConfig(here, name, walk, depth + 1);
            if (parent != null) {
                inherited = overlay(inherited, parent);
            }
        }
        return withReferences(inherited, here, top, walk, depth);
    }

    /** A solution-style config (files: [], references) keeps its paths in a project it names. */
    private Config withReferences(Config base, String here, Map<?, ?> top, Walk walk, int depth) {
        Config inherited = base;
        if (top.get("references") instanceof List<?> refs) {
            for (Object ref : refs) {
                Config referenced =
                        ref instanceof Map<?, ?> r ? referenced(here, r, walk, depth) : null;
                if (referenced != null && inherited.paths().isEmpty()) {
                    inherited = overlay(inherited, referenced);
                }
            }
        }
        return inherited;
    }

    private @Nullable Config referenced(String here, Map<?, ?> ref, Walk walk, int depth) {
        if (!(ref.get("path") instanceof String path)) {
            return null;
        }
        String target = RepoFiles.join(here, path);
        if (target == null) {
            return null;
        }
        return load(target.endsWith(".json") ? target : target + "/tsconfig.json", walk, depth + 1);
    }

    /** What a config file sets itself: a base URL and a whole paths table, each only if present. */
    private static Config own(String here, Map<?, ?> options) {
        String baseUrl =
                options.get("baseUrl") instanceof String b ? RepoFiles.join(here, b) : null;
        Map<String, List<String>> paths = new LinkedHashMap<>();
        if (options.get("paths") instanceof Map<?, ?> given) {
            for (Map.Entry<?, ?> e : given.entrySet()) {
                paths.put(String.valueOf(e.getKey()), strings(e.getValue()));
            }
        }
        return new Config(baseUrl, paths, here);
    }

    /** The base with what the over config sets: its base URL, and its paths table whole. */
    private static Config overlay(Config base, Config over) {
        boolean paths = !over.paths().isEmpty();
        return new Config(
                over.baseUrl() != null ? over.baseUrl() : base.baseUrl(),
                paths ? over.paths() : base.paths(),
                paths ? over.pathsDir() : base.pathsDir());
    }

    /** A string or a list of strings as a list. */
    private static List<String> strings(@Nullable Object value) {
        List<String> out = new ArrayList<>();
        if (value instanceof String one) {
            out.add(one);
        } else if (value instanceof List<?> many) {
            for (Object o : many) {
                if (o instanceof String str) {
                    out.add(str);
                }
            }
        }
        return out;
    }

    private @Nullable Config parentConfig(String here, String name, Walk walk, int depth) {
        // a package name (no leading dot) is not read: it lives in node_modules
        if (!name.startsWith(".")) {
            return null;
        }
        String joined = RepoFiles.join(here, name);
        if (joined == null) {
            return null;
        }
        String path = joined.endsWith(".json") ? joined : joined + ".json";
        return Files.isRegularFile(root.resolve(path)) ? load(path, walk, depth) : null;
    }
}
