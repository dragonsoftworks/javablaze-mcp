package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.web.Jsonc;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/** The shell commands that run test files, one for each module they stand in. */
record TestRun(Path root) {

    /** An Angular workspace and the project a command names; null when it has only one. */
    private record Angular(Path app, String project) {}

    /** One line per command, from the project root; a file no build is known for has none. */
    List<String> of(List<String> files) {
        Map<Path, TreeSet<String>> maven = new LinkedHashMap<>();
        Map<Path, TreeSet<String>> gradle = new LinkedHashMap<>();
        Map<Angular, TreeSet<String>> angular = new LinkedHashMap<>();
        for (String file : files) {
            if (!file.endsWith(".java")) {
                addAngular(angular, file);
                continue;
            }
            Path pom = above(file, d -> has(d, "pom.xml"), false);
            add(maven, pom, root.resolve(file));
            if (pom == null) {
                add(gradle, above(file, TestRun::gradle, false), root.resolve(file));
            }
        }
        List<String> runs = new ArrayList<>();
        maven.forEach((module, tests) -> runs.add(maven(module, tests)));
        gradle.forEach((module, tests) -> runs.add(gradle(module, tests)));
        angular.forEach((key, specs) -> runs.add(angular(key, specs)));
        return runs;
    }

    private void addAngular(Map<Angular, TreeSet<String>> angular, String file) {
        Path app = above(file, d -> has(d, "angular.json"), false);
        if (app == null) {
            return;
        }
        Path abs = root.resolve(file);
        List<Map.Entry<String, String>> projects = angularProjects(app);
        String project = null;
        if (projects.size() > 1) {
            project = angularProject(projects, app.relativize(abs));
            if (project == null) {
                return;
            }
        }
        angular.computeIfAbsent(new Angular(app, project), k -> new TreeSet<>())
                .add(abs.toString());
    }

    /** The Angular projects of a workspace: name and root relative to the workspace. */
    private static List<Map.Entry<String, String>> angularProjects(Path app) {
        Object parsed;
        try {
            parsed =
                    Jsonc.parse(
                            Files.readString(app.resolve("angular.json"), StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
        if (!(parsed instanceof Map<?, ?> top)
                || !(top.get("projects") instanceof Map<?, ?> projects)) {
            return List.of();
        }
        List<Map.Entry<String, String>> out = new ArrayList<>();
        for (Map.Entry<?, ?> e : projects.entrySet()) {
            if (!(e.getKey() instanceof String name)) {
                continue;
            }
            String folder = "";
            if (e.getValue() instanceof Map<?, ?> body && body.get("root") instanceof String r) {
                folder = slashed(Path.of(r).normalize());
                if (folder.equals(".")) {
                    folder = "";
                }
            }
            out.add(Map.entry(name, folder));
        }
        return out;
    }

    /** The project whose root holds a file, the longest root when several do. */
    private static String angularProject(List<Map.Entry<String, String>> projects, Path file) {
        String rel = slashed(file);
        String best = null;
        int longest = -1;
        for (Map.Entry<String, String> project : projects) {
            String folder = project.getValue();
            boolean holds = folder.isEmpty() || rel.equals(folder) || rel.startsWith(folder + "/");
            if (holds && folder.length() > longest) {
                longest = folder.length();
                best = project.getKey();
            }
        }
        return best;
    }

    private static void add(Map<Path, TreeSet<String>> modules, Path module, Path file) {
        if (module != null) {
            modules.computeIfAbsent(module, m -> new TreeSet<>()).add(file.toString());
        }
    }

    private String maven(Path module, TreeSet<String> files) {
        Path build =
                above(module, d -> has(d, "pom.xml") && text(d, "pom.xml").contains("<module>"));
        String tests = files.stream().map(TestRun::className).collect(Collectors.joining(","));
        if (build == null || build.equals(module)) {
            return in(module) + tool(module, "mvnw", "mvn") + " test -Dtest=" + tests;
        }
        return in(build)
                + tool(build, "mvnw", "mvn")
                + " -pl "
                + quoted(slashed(build.relativize(module)))
                + " -am test -Dtest="
                + tests
                + " -Dsurefire.failIfNoSpecifiedTests=false";
    }

    private String gradle(Path module, TreeSet<String> files) {
        Path settings =
                above(module, d -> has(d, "settings.gradle") || has(d, "settings.gradle.kts"));
        Path build = settings == null ? module : settings;
        String task =
                build.equals(module)
                        ? "test"
                        : ":" + slashed(build.relativize(module)).replace('/', ':') + ":test";
        return files.stream()
                .map(f -> " --tests '*" + className(f) + "'")
                .collect(
                        Collectors.joining(
                                "", in(build) + tool(build, "gradlew", "gradle") + " " + task, ""));
    }

    private String angular(Angular key, TreeSet<String> files) {
        String name = key.project() == null ? "" : " " + quoted(key.project());
        return files.stream()
                .map(f -> " --include=" + quoted(slashed(key.app().relativize(Path.of(f)))))
                .collect(
                        Collectors.joining(
                                "", in(key.app()) + "npx ng test" + name + " --watch=false", ""));
    }

    private static String className(String file) {
        String name = file.substring(file.replace('\\', '/').lastIndexOf('/') + 1);
        return name.substring(0, name.length() - ".java".length());
    }

    private String in(Path folder) {
        return folder.equals(root) ? "" : "cd " + quoted(slashed(root.relativize(folder))) + " && ";
    }

    /** The wrapper of the build, there or in a folder above it; else the installed tool. */
    private String tool(Path build, String wrapper, String installed) {
        Path at = above(build, d -> has(d, wrapper), false);
        if (at == null) {
            return installed;
        }
        return at.equals(build)
                ? "./" + wrapper
                : quoted(slashed(build.relativize(at)) + "/" + wrapper);
    }

    private static String slashed(Path path) {
        return path.toString().replace('\\', '/');
    }

    private static String quoted(String word) {
        return word.matches("[\\w./@+-]+") ? word : "'" + word.replace("'", "'\\''") + "'";
    }

    private Path above(String file, Predicate<Path> asked, boolean last) {
        return above(root.resolve(file).getParent(), asked, last);
    }

    /** The highest folder from the given one up to the root that is one. */
    private Path above(Path from, Predicate<Path> asked) {
        return above(from, asked, true);
    }

    private Path above(Path from, Predicate<Path> asked, boolean last) {
        Path found = null;
        for (Path d = from; d != null && d.startsWith(root); d = d.getParent()) {
            if (asked.test(d)) {
                found = d;
                if (!last) {
                    return found;
                }
            }
        }
        return found;
    }

    private static boolean gradle(Path folder) {
        return has(folder, "build.gradle") || has(folder, "build.gradle.kts");
    }

    private static boolean has(Path folder, String file) {
        return Files.isRegularFile(folder.resolve(file));
    }

    private static String text(Path folder, String file) {
        try {
            return Files.readString(folder.resolve(file), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }
}
