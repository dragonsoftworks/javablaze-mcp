package com.dragonsoftworks.javablaze.index.web;

import org.jspecify.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * The file an import specifier names: relative paths, tsconfig {@code paths} and {@code baseUrl},
 * and the source behind a package's build output.
 */
final class Modules {

    private static final String[] EXTENSIONS = {".ts", ".tsx", ".js", ".jsx", ".mjs", ".cjs"};
    private static final String[] JS_EXTENSIONS = {".js", ".jsx", ".mjs", ".cjs"};
    private static final Set<String> OUTPUT_FOLDERS = Set.of("dist", "build", "out", "lib");
    private static final String PACKAGE_JSON = "package.json";

    // regex: the extension of a built file, a declaration file included
    private static final Pattern BUILT = Pattern.compile("(\\.d)?\\.[cm]?[jt]s$");

    /** Kept for a specifier that names no file of the project. */
    private static final String MISSING = "";

    private final Path root;
    private final TsConfigs configs;
    private final Map<String, String> modules = new ConcurrentHashMap<>();
    private final Map<String, List<String>> entriesByPackage = new ConcurrentHashMap<>();

    /** The project's files by the last part of their path without its extension. */
    private final Map<String, List<String>> byName = new HashMap<>();

    Modules(Path root, List<String> files) {
        this.root = Objects.requireNonNull(root);
        this.configs = new TsConfigs(root);
        for (String f : files) {
            byName.computeIfAbsent(
                            stem(f.substring(f.lastIndexOf('/') + 1)), k -> new ArrayList<>())
                    .add(f);
        }
    }

    /** The file an import specifier names from a file, or null (external, missing, ambiguous). */
    @Nullable String module(String from, String spec) {
        // a barrel asks the same specifiers once per name: the file system is probed once
        String hit =
                modules.computeIfAbsent(
                        from + "\0" + spec,
                        k -> Objects.requireNonNullElse(resolveModule(from, spec), MISSING));
        return MISSING.equals(hit) ? null : hit;
    }

    private @Nullable String resolveModule(String from, String spec) {
        if (spec.startsWith("./")
                || spec.startsWith("../")
                || ".".equals(spec)
                || "..".equals(spec)) {
            String path = RepoFiles.join(RepoFiles.dir(from), spec);
            String hit = file(path);
            return hit != null || path == null ? hit : byTail(from, path);
        }
        TsConfigs.Config config = configs.configFor(RepoFiles.dir(from));
        if (config == null) {
            return null;
        }
        String viaPaths = viaPaths(config, spec);
        if (viaPaths != null) {
            return viaPaths;
        }
        return config.baseUrl() == null ? null : file(RepoFiles.join(config.baseUrl(), spec));
    }

    private @Nullable String viaPaths(TsConfigs.Config config, String spec) {
        String bestKey = null;
        String bestStar = null;
        for (String key : config.paths().keySet()) {
            String hit = starOf(key, spec);
            // the longest prefix wins, as TypeScript picks it
            if (hit != null && (bestKey == null || key.length() > bestKey.length())) {
                bestKey = key;
                bestStar = hit;
            }
        }
        if (bestKey == null) {
            return null;
        }
        String base = config.baseUrl() != null ? config.baseUrl() : config.pathsDir();
        Set<String> found = new TreeSet<>();
        for (String target : config.paths().get(bestKey)) {
            String path = RepoFiles.join(base, target.replace("*", bestStar));
            String hit = file(path);
            hit = hit == null ? sourceTwin(path) : hit;
            if (hit != null) {
                found.add(hit);
            }
        }
        return found.size() == 1 ? found.iterator().next() : null;
    }

    /**
     * What the {@code *} of a paths key matched in the specifier ("" for a key with none), or null.
     */
    private static @Nullable String starOf(String key, String spec) {
        int star = key.indexOf('*');
        if (star < 0) {
            return key.equals(spec) ? "" : null;
        }
        String tail = key.substring(star + 1);
        if (spec.length() < key.length() - 1
                || !spec.startsWith(key.substring(0, star))
                || !spec.endsWith(tail)) {
            return null;
        }
        return spec.substring(star, spec.length() - tail.length());
    }

    /**
     * The source file of a package entry that exists only as build output: the path is under an
     * output folder of a package, and exactly one string in its package.json names a file under
     * that folder, without a wildcard, whose build extension taken off is a source file.
     */
    private @Nullable String sourceTwin(@Nullable String path) {
        String pkg = path == null ? null : packageOf(path);
        if (pkg == null) {
            return null;
        }
        String rest = path.substring(pkg.isEmpty() ? 0 : pkg.length() + 1);
        String folder = rest.contains("/") ? rest.substring(0, rest.indexOf('/')) : "";
        Set<String> found = new TreeSet<>();
        for (String declared : OUTPUT_FOLDERS.contains(folder) ? entries(pkg) : List.<String>of()) {
            String prefix = "./" + folder + "/";
            String hit = null;
            if (declared.startsWith(prefix) && !declared.contains("*")) {
                String bare = BUILT.matcher(declared.substring(prefix.length())).replaceFirst("");
                hit = file(RepoFiles.join(pkg, bare));
            }
            if (hit != null) {
                found.add(hit);
            }
        }
        return found.size() == 1 ? found.iterator().next() : null;
    }

    /** Every string of a package's package.json, empty when it cannot be read. */
    private List<String> entries(String pkg) {
        return entriesByPackage.computeIfAbsent(
                pkg,
                p -> {
                    String text = RepoFiles.read(root, RepoFiles.in(p, PACKAGE_JSON));
                    return text == null ? List.of() : allStrings(Jsonc.parse(text));
                });
    }

    /** The nearest folder at or above a path's folder that holds a package.json, or null. */
    private @Nullable String packageOf(String path) {
        String d = RepoFiles.dir(path);
        while (true) {
            if (Files.isRegularFile(root.resolve(RepoFiles.in(d, PACKAGE_JSON)))) {
                return d;
            }
            if (d.isEmpty()) {
                return null;
            }
            d = RepoFiles.dir(d);
        }
    }

    /** Every string in a parsed JSON value. */
    private static List<String> allStrings(@Nullable Object json) {
        List<String> out = new ArrayList<>();
        if (json instanceof String s) {
            out.add(s);
        } else if (json instanceof Map<?, ?> map) {
            map.values().forEach(v -> out.addAll(allStrings(v)));
        } else if (json instanceof List<?> list) {
            list.forEach(v -> out.addAll(allStrings(v)));
        }
        return out;
    }

    /** The repo-relative file for a path without or with extension, or null. */
    private @Nullable String file(@Nullable String path) {
        if (path == null) {
            return null;
        }
        List<String> tries = new ArrayList<>();
        String bare = path;
        for (String js : JS_EXTENSIONS) {
            if (path.endsWith(js)) {
                // TypeScript writes the compiled extension in the specifier
                bare = path.substring(0, path.length() - js.length());
                for (String ext : EXTENSIONS) {
                    tries.add(bare + ext);
                }
            }
        }
        tries.add(path);
        for (String ext : EXTENSIONS) {
            tries.add(path + ext);
        }
        for (String ext : EXTENSIONS) {
            tries.add(path + "/index" + ext);
        }
        for (String t : tries) {
            if (Files.isRegularFile(root.resolve(t)) && Syntax.langOf(t) != null) {
                return t;
            }
        }
        return null;
    }

    private static String stem(String name) {
        for (String ext : EXTENSIONS) {
            if (name.endsWith(ext)) {
                return name.substring(0, name.length() - ext.length());
            }
        }
        return name;
    }

    /**
     * The one file that shares the longest tail, of two parts or more, with a path that is no file;
     * of several the one nearest to the importing file.
     */
    private @Nullable String byTail(String from, String path) {
        String[] want = stem(path).split("/");
        String[] near = from.split("/");
        String best = null;
        int most = 2;
        int nearest = -1;
        boolean tie = false;
        for (String f : byName.getOrDefault(want[want.length - 1], List.of())) {
            String[] parts = stem(f).split("/");
            int same = sharedTail(want, parts);
            if (same < most) {
                continue;
            }
            int lead = sharedLead(near, parts);
            if (same > most || lead > nearest) {
                best = f;
                most = same;
                nearest = lead;
                tie = false;
            } else {
                tie |= lead == nearest;
            }
        }
        return tie ? null : best;
    }

    private static int sharedTail(String[] a, String[] b) {
        int same = 0;
        while (same < Math.min(a.length, b.length)
                && a[a.length - 1 - same].equals(b[b.length - 1 - same])) {
            same++;
        }
        return same;
    }

    private static int sharedLead(String[] a, String[] b) {
        int same = 0;
        while (same < Math.min(a.length, b.length) && a[same].equals(b[same])) {
            same++;
        }
        return same;
    }
}
