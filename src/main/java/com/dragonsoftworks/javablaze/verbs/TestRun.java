package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.web.Jsonc;

import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import javax.xml.parsers.DocumentBuilderFactory;

/** The shell commands that run test files, one for each module they stand in. */
record TestRun(Path root) {

    /** An Angular workspace and the project a command names; null when it has only one. */
    private record Angular(Path app, String project) {}

    /** A Gradle module and the test task of one of its source sets. */
    private record Gradle(Path module, String task) {}

    private static final Pattern SOURCE_SET =
            Pattern.compile("(?:^|/)src/([^/]+)/(?:java|kotlin|groovy)/");
    private static final Pattern SOURCE_PATH =
            Pattern.compile("(?:^|/)src/[^/]+/(?:java|kotlin|groovy)/(.+)$");

    /** One line per command, from the project root; a file no build is known for has none. */
    List<String> of(List<String> files) {
        Map<Path, TreeSet<String>> maven = new LinkedHashMap<>();
        Map<Gradle, TreeSet<String>> gradle = new LinkedHashMap<>();
        Map<Angular, TreeSet<String>> angular = new LinkedHashMap<>();
        for (String file : files) {
            if (!file.endsWith(".java")) {
                addAngular(angular, file);
                continue;
            }
            Path pom = above(file, d -> has(d, "pom.xml"), false);
            add(maven, pom, root.resolve(file));
            if (pom == null) {
                addGradle(gradle, file);
            }
        }
        List<String> runs = new ArrayList<>();
        maven.forEach((module, tests) -> runs.add(maven(module, tests)));
        gradle.forEach((key, tests) -> runs.add(gradle(key, tests)));
        angular.forEach((key, specs) -> runs.add(angular(key, specs)));
        return runs;
    }

    private void addGradle(Map<Gradle, TreeSet<String>> gradle, String file) {
        Path module = above(file, TestRun::gradle, false);
        if (module == null) {
            return;
        }
        Path abs = root.resolve(file);
        String task =
                SOURCE_SET
                        .matcher(slashed(module.relativize(abs)))
                        .results()
                        .findFirst()
                        .map(m -> m.group(1))
                        .orElse("test");
        gradle.computeIfAbsent(new Gradle(module, task), k -> new TreeSet<>()).add(abs.toString());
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
        Path build = build(module);
        String tests = files.stream().map(TestRun::className).collect(Collectors.joining(","));
        if (build.equals(module)) {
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

    /** The outermost ancestor pom whose modules, including profiles and nested ones, hold it. */
    private Path build(Path module) {
        Path current = module.normalize();
        while (true) {
            Path next = null;
            for (Path d = current.getParent();
                    d != null && d.startsWith(root);
                    d = d.getParent().normalize()) {
                if (lists(d, current)) {
                    next = d;
                }
            }
            if (next == null) {
                return current;
            }
            current = next.normalize();
        }
    }

    private static boolean lists(Path folder, Path module) {
        if (!has(folder, "pom.xml")) {
            return false;
        }
        Path target = module.normalize();
        for (String entry : poms(folder)) {
            try {
                Path child = folder.resolve(entry.replace('\\', '/')).normalize();
                if (child.getFileName() != null
                        && "pom.xml".equals(child.getFileName().toString())) {
                    child = child.getParent();
                }
                if (child.equals(target)) {
                    return true;
                }
            } catch (RuntimeException e) {
                // an invalid module entry lists nothing
            }
        }
        return false;
    }

    /** The module entries of a pom under modules, profiles included; comments do not count. */
    private static List<String> poms(Path folder) {
        List<String> out = new ArrayList<>();
        try (InputStream in = Files.newInputStream(folder.resolve("pom.xml"))) {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature(
                    "http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            collect(factory.newDocumentBuilder().parse(in).getDocumentElement(), out);
        } catch (Exception e) {
            return List.of();
        }
        return out;
    }

    private static void collect(Node node, List<String> out) {
        if (node.getNodeType() == Node.ELEMENT_NODE) {
            String name = local(node);
            if ("module".equals(name)
                    && node.getParentNode() != null
                    && "modules".equals(local(node.getParentNode()))) {
                String text = node.getTextContent().trim();
                if (!text.isEmpty()) {
                    out.add(text);
                }
            }
            NodeList children = node.getChildNodes();
            for (int i = 0; i < children.getLength(); i++) {
                collect(children.item(i), out);
            }
        }
    }

    private static String local(Node node) {
        return node.getLocalName() != null ? node.getLocalName() : node.getNodeName();
    }

    private String gradle(Gradle key, TreeSet<String> files) {
        Path module = key.module();
        Path settings =
                above(module, d -> has(d, "settings.gradle") || has(d, "settings.gradle.kts"));
        Path build = settings == null ? module : settings;
        String task =
                (build.equals(module)
                                ? ""
                                : ":" + slashed(build.relativize(module)).replace('/', ':') + ":")
                        + key.task();
        return files.stream()
                .map(f -> " --tests '" + fullClassName(module, f) + "'")
                .collect(
                        Collectors.joining(
                                "", in(build) + tool(build, "gradlew", "gradle") + " " + task, ""));
    }

    private static String fullClassName(Path module, String file) {
        String rel = slashed(module.relativize(Path.of(file)));
        Matcher path = SOURCE_PATH.matcher(rel);
        if (!path.find()) {
            return className(file);
        }
        String name = path.group(1);
        int dot = name.lastIndexOf('.');
        if (dot > name.lastIndexOf('/')) {
            name = name.substring(0, dot);
        }
        return name.replace('/', '.');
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
