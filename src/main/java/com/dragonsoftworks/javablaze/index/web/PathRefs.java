package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.web.PathRef;
import com.dragonsoftworks.javablaze.model.web.Request;
import com.dragonsoftworks.javablaze.model.web.WebNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * String literals of web code (an argument, an array element or a constant value) that equal the
 * path of a Java route. The verb is unknown, so a reference is no verified call. Only whole-path
 * equality counts; a literal whose routes belong to several owners gives none.
 */
public final class PathRefs {

    private static final String PATTERN =
            "(arguments (string . (string_fragment) @f .))"
                    + " (array (string . (string_fragment) @f .))"
                    + " (variable_declarator value: (string . (string_fragment) @f .))";

    private PathRefs() {}

    /** The references in {@code files} to the paths of {@code routes}, sorted by file and line. */
    public static List<PathRef> find(
            Syntax syntax,
            Path root,
            List<String> files,
            List<Route> routes,
            List<Request> requests) {
        Map<String, List<Route>> byPath = new HashMap<>();
        for (Route r : routes) {
            String key = Join.normal(r.path());
            if (key != null) {
                byPath.computeIfAbsent(key, k -> new ArrayList<>()).add(r);
            }
        }
        if (byPath.isEmpty()) {
            return List.of();
        }
        Set<String> sent = new HashSet<>();
        requests.forEach(q -> sent.add(q.file() + ":" + q.line()));
        return files.parallelStream()
                        .flatMap(f -> of(syntax, root, f, byPath, sent).stream())
                        .sorted(
                                Comparator.comparing(PathRef::file)
                                        .thenComparingInt(PathRef::line)
                                        .thenComparing(PathRef::path))
                        .toList();
    }

    private static List<PathRef> of(
            Syntax syntax,
            Path root,
            String file,
            Map<String, List<Route>> byPath,
            Set<String> sent) {
        String text;
        try {
            text = Files.readString(root.resolve(file));
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
        return quoted(file, text) ? read(syntax, file, text, byPath, sent) : List.of();
    }

    /** Cheap prefilter: parse only a script file that holds a quoted slash. */
    private static boolean quoted(String file, String text) {
        return Syntax.langOf(file) != Syntax.Lang.HTML
                && (text.contains("\"/") || text.contains("'/"));
    }

    private static List<PathRef> read(
            Syntax syntax,
            String file,
            String text,
            Map<String, List<Route>> byPath,
            Set<String> sent) {
        List<PathRef> out = new ArrayList<>();
        for (Map<String, WebNode> row : syntax.query(file, text, PATTERN)) {
            WebNode f = row.get("f");
            String key = f == null || f.text() == null ? null : Join.normal(f.text());
            List<Route> hit = key == null ? null : byPath.get(key);
            if (hit == null || sent.contains(file + ":" + f.line()) || ambiguous(hit)) {
                continue;
            }
            for (Route r : hit) {
                out.add(new PathRef(f.text(), file, f.line(), r));
            }
        }
        return out;
    }

    /** Routes of one path under different owners: the literal cannot be told to one controller. */
    private static boolean ambiguous(List<Route> routes) {
        return routes.stream().map(r -> String.valueOf(r.owner())).distinct().count() > 1;
    }
}
