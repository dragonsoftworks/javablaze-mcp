package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.web.ts.Symbols;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.web.WebSymbol;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** The source of a file path: the outline of its top-level types and functions. */
record SourceFiles(Source source, Lookup lookup) {

    /** The file a path names, or the reply that says why there is none. */
    record FilePath(String file, String problem) {}

    /** The outline of the file a path names; null when the text is no path to answer. */
    String of(String asked, int[] budget) {
        FilePath path = path(asked);
        if (path == null) {
            return null;
        }
        return path.problem() != null ? path.problem() : outline(path.file(), budget);
    }

    /** What a path names; null when the text is no path to answer. */
    FilePath path(String asked) {
        // regex: tells a file path from a declared name
        boolean path =
                asked.indexOf(' ') < 0
                        && asked.indexOf('(') < 0
                        && (asked.indexOf('/') >= 0
                                || asked.matches(".+\\.(java|tsx?|jsx?|mjs|cjs|html)"));
        if (!path) {
            return null;
        }
        List<String> files = filesNamed(asked);
        if (files.size() > 1) {
            return new FilePath(null, several(asked, files));
        }
        if (!files.isEmpty() && declares(files.get(0))) {
            return new FilePath(files.get(0), null);
        }
        // without a folder the text may still be a name such as Config.html
        return files.isEmpty() && asked.indexOf('/') < 0
                ? null
                : new FilePath(null, lookup.noOutline(asked));
    }

    static String several(String asked, List<String> files) {
        return "Several files match " + asked + ":\n  " + String.join("\n  ", files) + "\n";
    }

    /**
     * The indexed files that are the path, else those that end in it; test files only when the path
     * is one of them or names no other file.
     */
    List<String> filesNamed(String asked) {
        List<String> all =
                Stream.concat(
                                lookup.index.files().stream().map(f -> Lookup.rel(f.path)),
                                lookup.index.webFiles().stream().map(Lookup::rel))
                        .sorted()
                        .distinct()
                        .toList();
        List<String> test =
                lookup.index
                        .testTypes()
                        .map(t -> Lookup.rel(t.file.path))
                        .sorted()
                        .distinct()
                        .toList();
        if (all.contains(asked) || test.contains(asked)) {
            return List.of(asked);
        }
        List<String> found = ending(all, asked);
        return found.isEmpty() ? ending(test, asked) : found;
    }

    private static List<String> ending(List<String> files, String asked) {
        return files.stream().filter(f -> f.endsWith("/" + asked)).toList();
    }

    private boolean declares(String file) {
        return !topTypes(file).isEmpty() || !topWeb(file).isEmpty();
    }

    /** One file's top-level types and functions, or the landmarks of a template. */
    private String outline(String file, int[] budget) {
        if (file.endsWith(".html")) {
            return new TemplateDocument(source).outline(file, budget);
        }
        List<Reply.Row> rows = new ArrayList<>();
        topTypes(file).forEach(t -> rows.addAll(source.typeRows(t, rows.isEmpty())));
        topWeb(file).forEach(d -> rows.addAll(source.webRows(d)));
        StringBuilder out = new StringBuilder();
        Reply.rows(out, rows);
        return out.toString();
    }

    /** The top-level types of a Java file. */
    List<FType> topTypes(String file) {
        if (!file.endsWith(".java")) {
            return List.of();
        }
        return Stream.concat(
                        lookup.index.files().stream().flatMap(f -> f.types.stream()),
                        lookup.index.testTypes().sorted(Comparator.comparingInt(t -> t.line)))
                .filter(t -> Lookup.rel(t.file.path).equals(file))
                .filter(t -> t.outer == null)
                .toList();
    }

    /** The top-level declarations of a web file; of a template, its components. */
    List<WebSymbol> topWeb(String file) {
        if (file.endsWith(".java")) {
            return List.of();
        }
        Symbols symbols = lookup.index.symbols();
        return file.endsWith(".html")
                ? symbols.templateOwners(file)
                : symbols.declared().stream()
                        .filter(d -> d.file().equals(file) && !"member".equals(d.kind()))
                        .toList();
    }
}
