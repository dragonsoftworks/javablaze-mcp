package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.rules.support.GeneratedFolders;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Tells output folders and generated sources from packages named like them. */
final class SourcePaths {

    static final Set<String> OUTPUT_FOLDERS = Set.of("target", "build");

    private SourcePaths() {}

    private static List<String> segments(String rel) {
        List<String> out = new ArrayList<>();
        for (String part : rel.replace('\\', '/').split("/")) {
            if (!part.isEmpty()) {
                out.add(part);
            }
        }
        return out;
    }

    /** The folder segments of a relative path; a folder path keeps its last segment. */
    private static List<String> folderSegments(String rel, boolean folder) {
        List<String> parts = segments(rel);
        if (!folder && !parts.isEmpty()) {
            parts.remove(parts.size() - 1);
        }
        return parts;
    }

    private static boolean hasGenerated(List<String> dirs, int from) {
        for (int i = from; i < dirs.size(); i++) {
            if (GeneratedFolders.isName(dirs.get(i))) {
                return true;
            }
        }
        return false;
    }

    /** Whether a path relative to an output folder lies under a generated folder. */
    static boolean hasGeneratedFolder(String rel) {
        return hasGenerated(folderSegments(rel, false), 0);
    }

    /**
     * Where the package folders begin: after {@code src/<set>/java}, else after what precedes a
     * package clause's path; the whole path when neither says.
     */
    private static int sourceRootLength(List<String> dirs, String pkg) {
        for (int i = 0; i + 2 < dirs.size(); i++) {
            if ("src".equals(dirs.get(i)) && "java".equals(dirs.get(i + 2))) {
                return i + 3;
            }
        }
        if (pkg != null && !pkg.isEmpty()) {
            String[] p = pkg.split("\\.");
            int at = dirs.size() - p.length;
            if (at >= 0 && matchesAt(dirs, at, p)) {
                return at;
            }
        }
        return dirs.size();
    }

    private static boolean matchesAt(List<String> dirs, int at, String[] p) {
        for (int i = 0; i < p.length; i++) {
            if (!p[i].equals(dirs.get(at + i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean outputFolderIn(List<String> dirs, int rootLength) {
        for (int i = 0; i < rootLength; i++) {
            if (OUTPUT_FOLDERS.contains(dirs.get(i))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasOutputFolder(List<String> dirs) {
        for (String d : dirs) {
            if (OUTPUT_FOLDERS.contains(d)) {
                return true;
            }
        }
        return false;
    }

    /** Whether a folder path is an output folder, not a package named target or build. */
    static boolean isOutputFolder(String rel) {
        List<String> dirs = folderSegments(rel, true);
        return outputFolderIn(dirs, sourceRootLength(dirs, null));
    }

    /** Whether a folder lies inside a source root (after src/set/java). */
    static boolean insideSourceRoot(String rel) {
        List<String> dirs = folderSegments(rel, true);
        return sourceRootLength(dirs, null) < dirs.size();
    }

    static boolean isGenerated(String rel, String pkg) {
        List<String> dirs = folderSegments(rel, false);
        if (dirs.contains("node_modules") || dirs.contains(".git")) {
            return false;
        }
        int root = sourceRootLength(dirs, pkg);
        for (int i = 0; i < root; i++) {
            if (OUTPUT_FOLDERS.contains(dirs.get(i)) && hasGenerated(dirs, i + 1)) {
                return true;
            }
        }
        return false;
    }

    static boolean inOutputFolder(String rel, String pkg) {
        List<String> dirs = folderSegments(rel, false);
        return outputFolderIn(dirs, sourceRootLength(dirs, pkg));
    }

    /** Whether a listed source stays: not in a real output folder, or generated under one. */
    static boolean keepJava(Path root, String rel) {
        return !hasOutputFolder(folderSegments(rel, false))
                || isGenerated(rel, "")
                || !inOutputFolder(rel, declaredPackage(root.resolve(rel)));
    }

    private static String declaredPackage(Path file) {
        try {
            return packageClause(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException e) {
            return "";
        }
    }

    static String packageClause(String text) {
        int start = afterTrivia(text, 0);
        if (start < 0 || !text.startsWith("package", start)) {
            return "";
        }
        int at = start + 7;
        if (at < text.length() && Character.isJavaIdentifierPart(text.charAt(at))) {
            return "";
        }
        at = skipWhitespace(text, at);
        int end = at;
        while (end < text.length()
                && (Character.isJavaIdentifierPart(text.charAt(end)) || text.charAt(end) == '.')) {
            end++;
        }
        return text.substring(at, end);
    }

    /** The first character after whitespace, comments and annotations; -1 when none. */
    private static int afterTrivia(String text, int from) {
        int i = from;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (c == '/' && i + 1 < text.length() && text.charAt(i + 1) == '/') {
                i = lineCommentEnd(text, i + 2);
            } else if (c == '/' && i + 1 < text.length() && text.charAt(i + 1) == '*') {
                i = blockCommentEnd(text, i + 2);
            } else if (c == '@') {
                i = annotationEnd(text, i + 1);
            } else {
                return i;
            }
        }
        return -1;
    }

    private static int lineCommentEnd(String text, int from) {
        int i = from;
        while (i < text.length() && text.charAt(i) != '\n') {
            i++;
        }
        return i;
    }

    private static int blockCommentEnd(String text, int from) {
        int i = from;
        while (i + 1 < text.length() && !(text.charAt(i) == '*' && text.charAt(i + 1) == '/')) {
            i++;
        }
        return Math.min(text.length(), i + 2);
    }

    private static int annotationEnd(String text, int from) {
        int i = from;
        while (i < text.length()
                && (Character.isJavaIdentifierPart(text.charAt(i)) || text.charAt(i) == '.')) {
            i++;
        }
        i = skipWhitespace(text, i);
        if (i >= text.length() || text.charAt(i) != '(') {
            return i;
        }
        int depth = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            i++;
            if (c == '(') {
                depth++;
            }
            if (c == ')') {
                depth--;
            }
            if (depth == 0) {
                break;
            }
        }
        return i;
    }

    private static int skipWhitespace(String text, int from) {
        int i = from;
        while (i < text.length() && Character.isWhitespace(text.charAt(i))) {
            i++;
        }
        return i;
    }
}
