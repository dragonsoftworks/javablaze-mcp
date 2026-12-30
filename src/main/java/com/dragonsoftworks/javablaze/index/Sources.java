package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.rules.support.GeneratedFolders;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * The one owner of what the index reads: the Java sources and configuration files under a root,
 * relative with '/', sorted. Hidden folders, dependency folders, other checkouts and what git
 * ignores are skipped; the generated sources of an ignored build folder are kept.
 */
public final class Sources {

    /**
     * The files one listing names, and every folder it entered with the time it had then. The
     * settings are no source: they decide which files are read and how imports resolve.
     */
    public record Listing(
            List<String> sources,
            List<String> configs,
            List<String> web,
            List<String> webTests,
            List<String> settings,
            Map<String, FileTime> folders) {

        /** Every file listed. */
        Set<String> files() {
            return Stream.of(sources, configs, web, webTests, settings)
                    .flatMap(List::stream)
                    .collect(Collectors.toCollection(TreeSet::new));
        }
    }

    private static final Set<String> OUTPUT_FOLDERS = Set.of("target", "build");

    private static final List<String> BUILD_FILES =
            List.of("pom.xml", "build.gradle", "build.gradle.kts");

    /** Git's ignored names under the root: relative, a folder with a trailing '/'. */
    private final Set<String> ignored;

    private final Path root;

    /** Every folder entered, by its first visit: its entries are read after that time. */
    private final Map<String, FileTime> folders = new HashMap<>();

    private final List<String> settings = new ArrayList<>();

    private Sources(Path root, Set<String> ignored) {
        this.root = Objects.requireNonNull(root);
        this.ignored = Objects.requireNonNull(ignored);
    }

    /** The Java sources and the configuration files under {@code root}. */
    public static Listing list(Path root) throws IOException {
        Path real = root.toRealPath();
        Optional<Path> checkout = checkoutTop(real);
        Sources sources =
                new Sources(
                        real,
                        checkout.isPresent() ? gitIgnored(checkout.orElseThrow(), real) : Set.of());
        List<String> configs =
                sources
                        .walk(
                                real,
                                f -> ConfigFiles.isConfigName(lastName(f)),
                                d -> hidden(d) || OUTPUT_FOLDERS.contains(lastName(d)),
                                false,
                                d -> false)
                        .stream()
                        .filter(r -> !isGenerated(r) && !isTest(r))
                        .toList();
        // a build folder with no build file beside it is listed whole: only generated/ stays
        List<String> java =
                sources.javaSources().stream()
                        .filter(r -> isGenerated(r) || !inOutputFolder(r))
                        .toList();
        Map<Boolean, List<String>> web =
                sources.webSources().stream()
                        .collect(Collectors.partitioningBy(Sources::isWebTest));
        return new Listing(
                java,
                configs,
                web.get(false),
                web.get(true),
                Stream.concat(
                                sources.settings.stream(),
                                checkout.map(top -> ignoreFilesAbove(top, real)).stream()
                                        .flatMap(List::stream))
                        .toList(),
                Map.copyOf(sources.folders));
    }

    /** Folders no web walk enters (dependency and output folders come from the shared rules). */
    private static final Set<String> WEB_SKIPPED = Set.of("dist", "build", "target", "coverage");

    private static boolean isWebFile(String rel) {
        String n = lastName(rel).toLowerCase(Locale.ROOT);
        boolean code =
                n.endsWith(".ts")
                        || n.endsWith(".tsx")
                        || n.endsWith(".js")
                        || n.endsWith(".jsx")
                        || n.endsWith(".html");
        return code && !n.endsWith(".min.js");
    }

    private static boolean isWebTest(String rel) {
        String n = lastName(rel).toLowerCase(Locale.ROOT);
        return n.contains(".test.") || n.contains(".spec.") || readsAsTestPath(rel);
    }

    private static boolean webPruned(String folder) {
        return hidden(folder) || WEB_SKIPPED.contains(lastName(folder));
    }

    private List<String> webRoots(List<String> manifests) {
        List<String> roots = new ArrayList<>();
        for (String m : manifests) {
            String dir = m.contains("/") ? m.substring(0, m.lastIndexOf('/')) : "";
            Path abs = dir.isEmpty() ? root : root.resolve(dir);
            // a build file only wraps the frontend (a node plugin) unless the folder has Java
            // sources
            boolean service =
                    Files.isDirectory(abs.resolve("src/main"))
                            && BUILD_FILES.stream()
                                    .anyMatch(b -> Files.isRegularFile(abs.resolve(b)));
            if (!service && roots.stream().noneMatch(r -> within(dir, r))) {
                roots.add(dir);
            }
        }
        return roots;
    }

    private static boolean within(String dir, String folder) {
        return folder.isEmpty() || dir.equals(folder) || dir.startsWith(folder + "/");
    }

    /**
     * The web files: under the outermost folder with a package.json and no Java build file (a
     * service folder is no web root; its frontend subfolder is), and the TypeScript outside such
     * folders with the templates beside it: presets and templates an app is made from.
     */
    private List<String> webSources() throws IOException {
        List<String> manifests =
                walk(
                        root,
                        f -> "package.json".equals(lastName(f)),
                        Sources::webPruned,
                        false,
                        d -> false);
        List<String> roots = webRoots(manifests);
        List<String> out = new ArrayList<>();
        for (String r : roots) {
            Path abs = r.isEmpty() ? root : root.resolve(r);
            String prefix = r.isEmpty() ? "" : r + "/";
            for (String rel :
                    walk(
                            abs,
                            f -> isWebFile(prefix + f),
                            Sources::webPruned,
                            false,
                            d -> false,
                            true)) {
                out.add(prefix + rel);
            }
        }
        Predicate<String> typed = f -> f.endsWith(".ts") || f.endsWith(".tsx");
        List<String> loose =
                roots.contains("")
                        ? List.of()
                        : walk(
                                root,
                                f -> typed.test(f) || f.endsWith(".html"),
                                d -> webPruned(d) || roots.contains(d),
                                false,
                                d -> false);
        Set<String> folders =
                loose.stream().filter(typed).map(Sources::folder).collect(Collectors.toSet());
        loose.stream().filter(f -> typed.test(f) || folders.contains(folder(f))).forEach(out::add);
        out.sort(null);
        return List.copyOf(out);
    }

    private static String folder(String rel) {
        return rel.contains("/") ? rel.substring(0, rel.lastIndexOf('/')) : "";
    }

    /** Whether a folder of the path (not its file name) is a generated-source folder. */
    private static boolean underGenerated(String r, int from) {
        int end = r.lastIndexOf('/');
        for (int at = from; at < end; ) {
            int next = r.indexOf('/', at + 1);
            if (next > at + 1 && GeneratedFolders.isName(r.substring(at + 1, next))) {
                return true;
            }
            at = next;
        }
        return false;
    }

    /**
     * A generated-source folder under build/ or target/ holds generated sources: read for routes
     * and supertypes only, never listed as project code.
     */
    public static boolean isGenerated(String rel) {
        String r = "/" + rel.replace('\\', '/');
        int b = Math.max(r.indexOf("/build/"), r.indexOf("/target/"));
        return b >= 0
                && underGenerated(r, b)
                && !r.contains("/node_modules/")
                && !r.contains("/.git/");
    }

    /** Whether the path is test code. */
    public static boolean isTest(String rel) {
        // an application starts in main sources: any src/ source set named for tests is test code
        return SRC_TEST.matcher("/" + rel.replace('\\', '/')).find();
    }

    private static final Pattern SRC_TEST =
            // regex: a source set folder under src/ whose name holds "test"
            Pattern.compile("/src/[^/]*(?:[tT]est)[^/]*/");

    private static final Pattern TEST_DIR =
            // regex: test folder names
            Pattern.compile("(?:^|/)[A-Za-z0-9]*(?:Test|Tests|Spec)/");

    private static final Pattern FIXTURE_DIR =
            // regex: fixture folder names
            Pattern.compile(
                    "(?:^|/)(?:[\\w.]+[-_]test(?:s|ing)?|testdata|testutils?|test[-_]utils?|fakes?|mocks?|__mocks__|stubs)/");

    private static final Pattern UNIT_DIR =
            // regex: unit-test folder names
            Pattern.compile("(?:^|/)(?:unittests|[\\w.]+[-_]unittests?)/");

    /**
     * Whether a path reads as test code by file name or folder name (wider than {@link #isTest}).
     */
    public static boolean readsAsTestPath(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        String name = lastName(path);
        String lowerName = name.toLowerCase(Locale.ROOT);
        if (lowerName.startsWith("test_")
                || lowerName.startsWith("test.")
                // regex: test file-name suffixes
                || lowerName.matches(
                        ".*[._-](test|tests|unittest|unittests|spec|specs)\\.[a-z0-9]+$")
                // regex: test class-name suffixes
                || name.matches(".*(Test|Tests|TestCase|Tester|Spec|Specs)\\.[A-Za-z0-9]+$")) {
            return true;
        }
        for (String d :
                "/tests/ /test/ /__tests__/ /spec/ /specs/ /testlib/ /testing/ /e2e/".split(" ")) {
            if (lower.contains(d)) {
                return true;
            }
        }
        for (String d : "test/ tests/ spec/ specs/ e2e/".split(" ")) {
            if (lower.startsWith(d)) {
                return true;
            }
        }
        return TEST_DIR.matcher(path).find()
                || FIXTURE_DIR.matcher(lower).find()
                || UNIT_DIR.matcher(lower).find();
    }

    private static boolean inOutputFolder(String rel) {
        return ("/" + rel).contains("/build/") || ("/" + rel).contains("/target/");
    }

    /**
     * The checkout's sources, plus the files under the output folder of a build unit: all of them
     * when git does not ignore the folder, else only those under a generated folder.
     */
    private List<String> javaSources() throws IOException {
        List<Path> outputs = new ArrayList<>();
        Map<Boolean, List<String>> found =
                walk(
                                root,
                                f -> f.endsWith(".java") || isSetting(f),
                                Sources::hidden,
                                false,
                                d -> unitOutput(d, outputs))
                        .stream()
                        .collect(Collectors.partitioningBy(Sources::isSetting));
        settings.addAll(found.get(true));
        Set<String> out = new TreeSet<>(found.get(false));
        for (Path output : outputs) {
            boolean isIgnored = ignored.contains(relative(root, output) + "/");
            String prefix = relative(root, output) + "/";
            for (String rel :
                    walk(
                            output,
                            f -> f.endsWith(".java"),
                            Sources::generatedPrune,
                            true,
                            d -> false)) {
                if (!isIgnored || underGenerated("/" + rel, 0)) {
                    out.add(prefix + rel);
                }
            }
        }
        return List.copyOf(out);
    }

    /** Whether {@code dir} is a build unit's output folder; one outside buildSrc joins outputs. */
    private static boolean unitOutput(Path dir, List<Path> outputs) {
        Path unit = dir.getParent();
        if (unit == null
                || !OUTPUT_FOLDERS.contains(dir.getFileName().toString())
                || BUILD_FILES.stream().noneMatch(f -> Files.isRegularFile(unit.resolve(f)))) {
            return false;
        }
        if (!"buildSrc".equals(unit.getFileName().toString())) {
            outputs.add(dir);
        }
        return true;
    }

    private static boolean hidden(String folder) {
        String name = lastName(folder);
        return name.startsWith(".") || "node_modules".equals(name);
    }

    /** Under an output folder only the classes folders are left out. */
    private static boolean generatedPrune(String folder) {
        return hidden(folder) || "classes".equals(folder) || "test-classes".equals(folder);
    }

    private static boolean isSetting(String rel) {
        String n = lastName(rel);
        return BUILD_FILES.contains(n) || SETTINGS.matcher(n).matches();
    }

    private static final Pattern SETTINGS =
            // regex: the names of ignore rules, package manifests and TypeScript configs
            Pattern.compile("\\.gitignore|package\\.json|(?:.+\\.)?[tj]sconfig(?:[.-].+)?\\.json");

    private static String lastName(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    /**
     * The sorted relative paths of the files {@code file} accepts under {@code dir}; a folder
     * {@code prune}, {@code cut}, another checkout or (unless {@code forced}) git ignores is not
     * entered.
     */
    private List<String> walk(
            Path dir,
            Predicate<String> file,
            Predicate<String> prune,
            boolean forced,
            Predicate<Path> cut)
            throws IOException {
        return walk(dir, file, prune, forced, cut, false);
    }

    private List<String> walk(
            Path dir,
            Predicate<String> file,
            Predicate<String> prune,
            boolean forced,
            Predicate<Path> cut,
            boolean keepGenerated)
            throws IOException {
        Collector collector = new Collector(dir, file, prune, forced, cut, keepGenerated);
        Files.walkFileTree(dir, collector);
        collector.out.sort(null);
        return collector.out;
    }

    /** One walk: it gathers the wanted files, relative to the folder it started in. */
    private final class Collector extends SimpleFileVisitor<Path> {
        final List<String> out = new ArrayList<>();
        private final Path dir;
        private final String base;
        private final Predicate<String> file;
        private final Predicate<String> prune;
        private final boolean forced;
        private final Predicate<Path> cut;
        private final boolean keepGenerated;

        Collector(
                Path dir,
                Predicate<String> file,
                Predicate<String> prune,
                boolean forced,
                Predicate<Path> cut,
                boolean keepGenerated) {
            this.dir = dir;
            this.base = dir.equals(root) ? "" : relative(root, dir) + "/";
            this.file = file;
            this.prune = prune;
            this.forced = forced;
            this.cut = cut;
            this.keepGenerated = keepGenerated;
        }

        @Override
        public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes a) {
            if (d.equals(dir)) {
                folders.putIfAbsent(relative(root, d), Freshness.settled(a.lastModifiedTime()));
                return FileVisitResult.CONTINUE;
            }
            String rel = relative(dir, d);
            boolean skip =
                    otherCheckout(d)
                            || cut.test(d)
                            || prune.test(rel)
                            || (!forced
                                    && ignored.contains(base + rel + "/")
                                    && !(keepGenerated && GeneratedFolders.isName(lastName(rel))));
            if (skip) {
                return FileVisitResult.SKIP_SUBTREE;
            }
            folders.putIfAbsent(base + rel, Freshness.settled(a.lastModifiedTime()));
            return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult visitFile(Path f, BasicFileAttributes a) {
            String rel = relative(dir, f);
            if (a.isRegularFile() && file.test(rel) && (forced || !ignored.contains(base + rel))) {
                out.add(rel);
            }
            return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult visitFileFailed(Path f, IOException e) {
            return FileVisitResult.CONTINUE;
        }
    }

    /**
     * Whether a folder is another checkout: a clone ({@code .git} folder) or a linked worktree
     * ({@code .git} file naming a worktrees folder). A submodule stays part of the checkout.
     */
    private static boolean otherCheckout(Path dir) {
        Path git = dir.resolve(".git");
        if (Files.isDirectory(git)) {
            return true;
        }
        if (!Files.isRegularFile(git)) {
            return false;
        }
        try {
            return Files.readString(git, StandardCharsets.UTF_8).contains("/worktrees/");
        } catch (IOException e) {
            return false;
        }
    }

    /** The top folder of the checkout {@code real} is in; empty outside a checkout. */
    private static Optional<Path> checkoutTop(Path real) {
        return Stream.iterate(real, Objects::nonNull, Path::getParent)
                .filter(at -> Files.exists(at.resolve(".git")))
                .findFirst();
    }

    /**
     * Where git reads ignore rules for {@code real} above it, as paths from it ({@code
     * ../.gitignore}), up to the checkout top. Named whether or not the file is there: adding one
     * moves no folder the listing entered.
     */
    private static List<String> ignoreFilesAbove(Path top, Path real) {
        int depth = top.equals(real) ? 0 : top.relativize(real).getNameCount();
        return IntStream.rangeClosed(1, depth)
                .mapToObj(up -> "../".repeat(up) + ".gitignore")
                .toList();
    }

    /**
     * What the {@code .gitignore} files of a checkout name under {@code real}, relative to it. Any
     * git failure fails the listing rather than take ignored files as input.
     */
    private static Set<String> gitIgnored(Path checkout, Path real) throws IOException {
        String spec = checkout.relativize(real).toString();
        String listed =
                git(
                        checkout,
                        "ls-files",
                        "--others",
                        "--ignored",
                        "--exclude-per-directory=.gitignore",
                        "--directory",
                        "-z",
                        "--",
                        spec.isEmpty() ? "." : spec);
        String prefix = real + "/";
        Set<String> names = new TreeSet<>();
        for (String name : listed.split("\0")) {
            String abs = checkout.resolve(name) + (name.endsWith("/") ? "/" : "");
            if (!name.isEmpty() && abs.startsWith(prefix)) {
                names.add(abs.substring(prefix.length()));
            }
        }
        return names;
    }

    private static String git(Path cwd, String... args) throws IOException {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        Process git =
                new ProcessBuilder(command)
                        .directory(cwd.toFile())
                        .redirectError(ProcessBuilder.Redirect.DISCARD)
                        .start();
        try (InputStream in = git.getInputStream()) {
            String out = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            if (git.waitFor() != 0) {
                throw new IOException("git " + args[0] + " failed in " + cwd);
            }
            return out;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            git.destroy();
            throw new IOException("interrupted while reading the git ignore rules", e);
        }
    }

    private static String relative(Path dir, Path p) {
        return dir.relativize(p).toString().replace(p.getFileSystem().getSeparator(), "/");
    }
}
