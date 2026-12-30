package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.SourceIndex;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.Site;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/** The names written as text in the repo: string literals, templates, resources and scripts. */
final class UnusedText {

    private static final Set<String> RESOURCE_EXTENSIONS =
            Set.of("xml", "yml", "yaml", "properties", "html", "sql", "txt");

    private static final Set<String> SKIPPED_FOLDERS =
            Set.of(
                    ".git",
                    ".gradle",
                    ".idea",
                    ".mvn",
                    "node_modules",
                    "target",
                    "build",
                    "dist",
                    "coverage");

    private static final Set<String> SCRIPT_FOLDERS = Set.of("bin", "tools", "checks", "scripts");

    private static final Set<String> SCRIPT_EXTENSIONS =
            Set.of("sh", "bash", "zsh", "mjs", "cjs", "py", "rb", "pl", "ps1", "bat", "cmd");

    private final Lookup lookup;
    private final Set<String> pathText = new HashSet<>();
    private Set<String> names;

    UnusedText(Lookup lookup) {
        this.lookup = Objects.requireNonNull(lookup);
    }

    synchronized Set<String> names() {
        if (names == null) {
            names = scan();
        }
        return names;
    }

    synchronized Set<String> pathText() {
        if (names == null) {
            names = scan();
        }
        return pathText;
    }

    private Set<String> scan() {
        Set<String> out = new HashSet<>();
        addSiteNames(out);
        SourceIndex index = lookup.index;
        Path root = Path.of(index.root);
        addJavaStrings(root, index, out);
        for (String path : index.webFiles()) {
            String text = read(root.resolve(path));
            if (text != null) {
                identifiers(text, out);
            }
        }
        scanResources(root, out);
        return out;
    }

    private void addSiteNames(Set<String> out) {
        List<Site> sites = new ArrayList<>();
        lookup.index.allSites().forEach(sites::add);
        lookup.index.allTestSites().forEach(sites::add);
        for (Site s : sites) {
            if ("<init>".equals(s.name)) {
                continue;
            }
            if (s.methodRef || lookup.typing.resolve(s).candidates().isEmpty()) {
                out.add(s.name);
            }
        }
    }

    private void addJavaStrings(Path root, SourceIndex index, Set<String> out) {
        Set<String> java = new LinkedHashSet<>();
        for (FFile f : index.files()) {
            java.add(f.path);
        }
        index.testTypes().forEach(t -> java.add(t.file.path));
        for (String path : java) {
            String text = read(root.resolve(path));
            if (text != null) {
                stringNames(text, out);
            }
        }
    }

    private void scanResources(Path root, Set<String> out) {
        try {
            Files.walkFileTree(root, new ResourceVisitor(root, out, pathText));
        } catch (IOException ignored) {
            // unreadable folders leave the names they hold out; the rest still count
        }
    }

    private static String read(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    private static void stringNames(String src, Set<String> out) {
        int n = src.length();
        int i = 0;
        while (i < n) {
            char c = src.charAt(i);
            if (c == '/' && i + 1 < n) {
                i = comment(src, i);
            } else if (c == '\'') {
                i = charLiteral(src, i + 1);
            } else if (c == '"') {
                i = quote(src, i, out);
            } else {
                i++;
            }
        }
    }

    private static int comment(String src, int i) {
        int n = src.length();
        char next = src.charAt(i + 1);
        if (next == '/') {
            int j = i + 2;
            while (j < n && src.charAt(j) != '\n') {
                j++;
            }
            return j;
        }
        if (next == '*') {
            int j = i + 2;
            while (j + 1 < n && !(src.charAt(j) == '*' && src.charAt(j + 1) == '/')) {
                j++;
            }
            return Math.min(n, j + 2);
        }
        return i + 1;
    }

    private static int quote(String src, int i, Set<String> out) {
        boolean block =
                i + 2 < src.length() && src.charAt(i + 1) == '"' && src.charAt(i + 2) == '"';
        return block ? textBlock(src, i + 3, out) : stringLiteral(src, i + 1, out);
    }

    private static int charLiteral(String src, int i) {
        while (i < src.length()) {
            char c = src.charAt(i);
            i++;
            if (c == '\\' && i < src.length()) {
                i++;
            } else if (c == '\'') {
                return i;
            }
        }
        return i;
    }

    private static int stringLiteral(String src, int i, Set<String> out) {
        while (i < src.length()) {
            char c = src.charAt(i);
            if (c == '\\') {
                i = Math.min(src.length(), i + 2);
            } else if (c == '"') {
                return i + 1;
            } else {
                i = identifierAt(src, i, out);
            }
        }
        return i;
    }

    private static int textBlock(String src, int i, Set<String> out) {
        while (i < src.length()) {
            char c = src.charAt(i);
            if (c == '\\') {
                i = Math.min(src.length(), i + 2);
            } else if (c == '"'
                    && i + 2 < src.length()
                    && src.charAt(i + 1) == '"'
                    && src.charAt(i + 2) == '"') {
                return i + 3;
            } else {
                i = identifierAt(src, i, out);
            }
        }
        return i;
    }

    private static void pathAt(String text, int i, Set<String> out) {
        if (text.charAt(i) != '/' || i + 1 >= text.length()) {
            return;
        }
        int end = i + 1;
        while (end < text.length() && isPathChar(text.charAt(end))) {
            end++;
        }
        if (end > i + 1) {
            out.add(text.substring(i, end));
        }
    }

    private static void pathTokens(String text, Set<String> out) {
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '/') {
                pathAt(text, i, out);
            }
        }
    }

    private static boolean isPathChar(char c) {
        return Character.isLetterOrDigit(c)
                || c == '/'
                || c == '-'
                || c == '_'
                || c == '.'
                || c == '{'
                || c == '}';
    }

    private static int identifierAt(String text, int i, Set<String> out) {
        char c = text.charAt(i);
        if (!isStart(c)) {
            return i + 1;
        }
        int start = i;
        i++;
        while (i < text.length() && isPart(text.charAt(i))) {
            i++;
        }
        out.add(text.substring(start, i));
        return i;
    }

    static void identifiers(String text, Set<String> out) {
        if (text == null) {
            return;
        }
        int i = 0;
        while (i < text.length()) {
            int next = identifierAt(text, i, out);
            i = next > i ? next : i + 1;
        }
    }

    private static boolean isStart(char c) {
        return Character.isLetter(c) || c == '_' || c == '$';
    }

    private static boolean isPart(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '$';
    }

    private static final class ResourceVisitor extends SimpleFileVisitor<Path> {

        private final Path root;
        private final Set<String> names;
        private final Set<String> pathText;

        ResourceVisitor(Path root, Set<String> names, Set<String> pathText) {
            this.root = root;
            this.names = names;
            this.pathText = pathText;
        }

        @Override
        public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
            Path name = dir.getFileName();
            if (name == null) {
                return FileVisitResult.CONTINUE;
            }
            String folder = name.toString();
            boolean skip = folder.startsWith(".") || SKIPPED_FOLDERS.contains(folder);
            if (skip && !dir.equals(root)) {
                return FileVisitResult.SKIP_SUBTREE;
            }
            return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
            String name = file.getFileName().toString();
            int dot = name.lastIndexOf('.');
            String ext = dot > 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
            if (!readableFile(file, name, ext)) {
                return FileVisitResult.CONTINUE;
            }
            String text = read(file);
            if (text == null) {
                return FileVisitResult.CONTINUE;
            }
            identifiers(text, names);
            if (isScript(file, ext, dot, text)) {
                pathTokens(text, pathText);
            }
            return FileVisitResult.CONTINUE;
        }

        private boolean readableFile(Path file, String name, String ext) {
            int dot = name.lastIndexOf('.');
            if (dot > 0
                    && (RESOURCE_EXTENSIONS.contains(ext)
                            || "factories".equals(ext)
                            || SCRIPT_EXTENSIONS.contains(ext))) {
                return true;
            }
            if (dot < 0) {
                return true;
            }
            String rel = root.relativize(file).toString().replace('\\', '/');
            return ("/" + rel).contains("/META-INF/") || scriptFolder(file);
        }

        private static boolean scriptFolder(Path file) {
            Path parent = file.getParent();
            return parent != null
                    && parent.getFileName() != null
                    && SCRIPT_FOLDERS.contains(parent.getFileName().toString());
        }

        private static boolean isScript(Path file, String ext, int dot, String text) {
            return SCRIPT_EXTENSIONS.contains(ext)
                    || scriptFolder(file)
                    || (dot < 0 && text.startsWith("#!"));
        }
    }
}
