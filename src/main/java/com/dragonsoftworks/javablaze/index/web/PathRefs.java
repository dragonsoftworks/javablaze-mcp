package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.web.PathRef;
import com.dragonsoftworks.javablaze.model.web.Request;
import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.Fold;

import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Strings and templates of web code that equal the path of a Java route. The verb is unknown, so a
 * reference is no verified call. Only whole-path equality counts, an unknown part of a template
 * against a path variable; a literal whose routes belong to several owners gives none.
 */
public final class PathRefs {

    private static final String TEXT = "[(string) (template_string)] @f";

    /** Where a value may be a URL; an attribute of an element is a link, not a request. */
    private static final String PATTERN =
            "(arguments "
                    + TEXT
                    + ")"
                    + " (array "
                    + TEXT
                    + ")"
                    + " (variable_declarator value: "
                    + TEXT
                    + ")"
                    + " (pair key: (_) @k value: "
                    + TEXT
                    + ")"
                    + " (ternary_expression consequence: "
                    + TEXT
                    + ")"
                    + " (ternary_expression alternative: "
                    + TEXT
                    + ")"
                    + " (return_statement "
                    + TEXT
                    + ")"
                    + " (arrow_function body: "
                    + TEXT
                    + ")"
                    + " (parenthesized_expression "
                    + TEXT
                    + ")"
                    + " (assignment_pattern right: "
                    + TEXT
                    + ")"
                    + " (object_assignment_pattern right: "
                    + TEXT
                    + ")";

    /** Keys whose value is a screen's address. */
    private static final Set<String> SCREEN_KEYS =
            Set.of("path", "to", "href", "pathname", "redirectTo");

    /** How far under the line of its call a request's URL may stand. */
    private static final int NEAR = 6;

    /** A path a file already sends a request to, and where. */
    private record Sent(int line, @Nullable String path) {}

    /** The variable a generated client method holds its path in: a definition, not a use. */
    private static final String GENERATED = "localVarPath";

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
        Map<String, List<Sent>> sent = new HashMap<>();
        for (Request q : requests) {
            sent.computeIfAbsent(q.file(), k -> new ArrayList<>())
                    .add(new Sent(q.line(), path(q.url())));
        }
        return files.parallelStream()
                .flatMap(f -> of(syntax, root, f, byPath, sent.getOrDefault(f, List.of())).stream())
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
            List<Sent> sent) {
        String text = RepoFiles.read(root, file);
        return text != null && quoted(file, text)
                ? read(syntax, file, text, byPath, sent)
                : List.of();
    }

    /** Cheap prefilter: parse only a script file that holds a quoted slash. */
    private static boolean quoted(String file, String text) {
        return Syntax.langOf(file) != Syntax.Lang.HTML
                && (text.contains("\"/") || text.contains("'/") || text.contains("`/"))
                && !text.contains(GENERATED);
    }

    private static List<PathRef> read(
            Syntax syntax,
            String file,
            String text,
            Map<String, List<Route>> byPath,
            List<Sent> sent) {
        List<PathRef> out = new ArrayList<>();
        for (Map<String, WebNode> row : syntax.query(file, text, PATTERN)) {
            WebNode f = row.get("f");
            WebNode k = row.get("k");
            // a quoted key has no text of its own
            boolean screen = k != null && k.text() != null && SCREEN_KEYS.contains(k.text());
            Map<String, String> urls = new LinkedHashMap<>();
            for (String url : screen ? List.<String>of() : Fold.foldOpen(f, Fold.Scope.NONE)) {
                String key = path(url);
                if (key != null && sent.stream().noneMatch(s -> covers(s, key, f.line()))) {
                    urls.putIfAbsent(key, url);
                }
            }
            urls.forEach((key, url) -> {
                List<Route> hit = byPath.getOrDefault(key, List.of());
                if (!ambiguous(hit)) {
                    hit.forEach(r -> out.add(new PathRef(url, file, f.line(), r)));
                }
            });
        }
        return out.stream().distinct().toList();
    }

    private static boolean covers(Sent s, String key, int line) {
        return s.line() == line
                || key.equals(s.path()) && s.line() < line && line - s.line() <= NEAR;
    }

    /** The path of a URL as {@link Join#normal} has it, without its query. */
    private static @Nullable String path(String url) {
        int query = url.indexOf('?');
        String p = query < 0 ? url : url.substring(0, query);
        int slash = p.lastIndexOf('/');
        // an unknown part glued to the last literal is the query
        while (p.endsWith(Fold.ANY) && p.length() - Fold.ANY.length() > slash + 1) {
            p = p.substring(0, p.length() - Fold.ANY.length());
        }
        return Join.normal(p);
    }

    /** Routes of one path under different owners: the literal cannot be told to one controller. */
    private static boolean ambiguous(List<Route> routes) {
        return routes.stream().map(r -> String.valueOf(r.owner())).distinct().count() > 1;
    }
}
