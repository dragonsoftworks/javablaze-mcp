package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.web.ts.Symbols;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.web.WebSymbol;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** The source of a file path: a short file as it is, a longer one as an outline. */
record SourceFiles(Source source, Lookup lookup) {

    /** The lines a file without an outline gives at once. */
    private static final int FIRST = 400;

    /** The line or range of lines written after a path's colon. */
    private static final Pattern LINES = Pattern.compile("(\\d{1,9})(?:-(\\d{1,9}))?");

    /** The file a path names, or the reply that says why there is none. */
    record FilePath(String file, String problem) {}

    /** A path, with its optional line or range of lines. */
    record PathTarget(String path, int first, int last) {}

    /** The lines of a file, or why it is not text. */
    record Text(List<String> lines, String problem) {}

    /** The files read by the question being answered, so each is read once. */
    private static final ThreadLocal<Map<String, Text>> READS = new ThreadLocal<>();

    static Map<String, Text> beginReads() {
        Map<String, Text> previous = READS.get();
        READS.set(new HashMap<>());
        return previous;
    }

    static void endReads(Map<String, Text> previous) {
        if (previous == null) {
            READS.remove();
        } else {
            READS.set(previous);
        }
    }

    /** Reads a file once for the question; non-UTF-8 text falls back to ISO-8859-1. */
    static Text read(Lookup lookup, String path) {
        Map<String, Text> reads = READS.get();
        if (reads != null && reads.containsKey(path)) {
            return reads.get(path);
        }
        Text text = readDisk(lookup, path);
        if (reads != null) {
            reads.put(path, text);
        }
        return text;
    }

    private static Text readDisk(Lookup lookup, String path) {
        Path file = lookup.disk().real(path);
        if (file == null || !Files.isRegularFile(file)) {
            return new Text(List.of(), null);
        }
        byte[] bytes;
        try {
            bytes = Files.readAllBytes(file);
        } catch (IOException e) {
            return new Text(List.of(), null);
        }
        for (byte b : bytes) {
            if (b == 0) {
                return new Text(List.of(), path + " is not text\n");
            }
        }
        String content;
        CharsetDecoder decoder =
                StandardCharsets.UTF_8
                        .newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            content = decoder.decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            content = new String(bytes, StandardCharsets.ISO_8859_1);
        }
        return new Text(lines(content), null);
    }

    private static List<String> lines(String content) {
        if (content.isEmpty()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new StringReader(content))) {
            for (String line; (line = reader.readLine()) != null; ) {
                out.add(line);
            }
        } catch (IOException e) {
            return List.of();
        }
        return out;
    }

    static String shownLine(String text) {
        if (text.length() <= Source.LINE_CHARS) {
            return text;
        }
        return text.substring(0, Source.LINE_CHARS)
                + " ... [line cut: "
                + text.length()
                + " chars]";
    }

    /** The code or outline of the file a path names; null when the text is no path to answer. */
    String of(String asked, int[] budget) {
        FilePath path = path(asked);
        if (path == null) {
            return null;
        }
        if (path.problem() == null) {
            return declared(path.file(), budget);
        }
        List<String> files = filesNamed(asked);
        return files.size() == 1 ? undeclared(files.get(0), budget) : path.problem();
    }

    /** What a path names; null when the text is no path to answer. */
    FilePath path(String asked) {
        PathTarget target = target(asked);
        if (target == null) {
            return null;
        }
        String path = target.path();
        List<String> files = filesNamed(path);
        if (files.size() > 1) {
            return new FilePath(null, several(asked, files));
        }
        if (!files.isEmpty() && declares(files.get(0))) {
            return new FilePath(files.get(0), null);
        }
        // without a folder the text may still be a name such as Config.html
        return files.isEmpty() && path.indexOf('/') < 0
                ? null
                : new FilePath(null, lookup.noOutline(asked));
    }

    /**
     * The path a target writes, with its optional line or range of lines; null when the text is not
     * a path but a declared name such as a method signature.
     */
    static PathTarget target(String asked) {
        String path = asked;
        int first = 0;
        int last = 0;
        int colon = asked.lastIndexOf(':');
        if (colon > 0) {
            Matcher lines = LINES.matcher(asked.substring(colon + 1));
            if (lines.matches()) {
                path = asked.substring(0, colon);
                first = Integer.parseInt(lines.group(1));
                last = lines.group(2) == null ? first : Integer.parseInt(lines.group(2));
            }
        }
        return isPath(path) ? new PathTarget(path, first, last) : null;
    }

    /** Whether the text is written as a file path, not as a declared name or route. */
    static boolean isPath(String asked) {
        if (Grammar.isRoute(asked)) {
            return false;
        }
        if (isCode(asked)) {
            return true;
        }
        return asked.indexOf('/') >= 0
                && asked.indexOf(' ') < 0
                && asked.indexOf('(') < 0
                && asked.indexOf(')') < 0;
    }

    private static boolean isCode(String path) {
        // regex: the name of a Java, web or template file
        return path.matches(".+\\.(java|tsx?|jsx?|mjs|cjs|html)");
    }

    static String several(String asked, List<String> files) {
        return "Several files match " + asked + ":\n  " + String.join("\n  ", files) + "\n";
    }

    /**
     * The indexed files that are the path, else those that end in it; test files only when the path
     * is one of them or names no other file. A code file the index leaves out, such as an ignored
     * one, answers for its whole path.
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
                Stream.concat(
                                lookup.index.testTypes().map(t -> Lookup.rel(t.file.path)),
                                lookup.index.webTestFiles().stream().map(Lookup::rel))
                        .sorted()
                        .distinct()
                        .toList();
        if (all.contains(asked) || test.contains(asked)) {
            return List.of(asked);
        }
        List<String> found = ending(all, asked);
        if (found.isEmpty()) {
            found = ending(test, asked);
        }
        return found.isEmpty() && isCode(asked) && lookup.disk().hasFile(asked)
                ? List.of(asked)
                : found;
    }

    private static List<String> ending(List<String> files, String asked) {
        return files.stream().filter(f -> f.endsWith("/" + asked)).toList();
    }

    /** A file with declarations: its code when short, else its outline. */
    private String declared(String file, int[] budget) {
        Text text = read(lookup, file);
        if (text.problem() != null) {
            return text.problem();
        }
        int length = text.lines().size();
        if (length == 0 || length > Math.min(Source.SHORT, budget[0]) || file.endsWith(".html")) {
            return outline(file, budget);
        }
        return code(file, length, budget).toString();
    }

    /** A file nothing can be outlined of, such as a spec: its code, the first lines when long. */
    private String undeclared(String file, int[] budget) {
        Text text = read(lookup, file);
        if (text.problem() != null) {
            return text.problem();
        }
        int length = text.lines().size();
        int shown = Math.min(length, Math.min(FIRST, budget[0]));
        StringBuilder out = shown == 0 ? new StringBuilder() : code(file, shown, budget);
        if (shown < length) {
            out.append(length).append(" lines, the next: ");
            int last = Math.min(length, shown + Source.CODE_LINES);
            Source.appendCall(out, file, shown + 1, last);
        } else if (length == 0) {
            out.append(file).append(" has 0 lines\n");
        }
        return out.toString();
    }

    private StringBuilder code(String file, int last, int[] budget) {
        StringBuilder out = new StringBuilder();
        source.appendCode(out, file + ":1-" + last, file, 1, last, budget);
        return out;
    }

    private boolean declares(String file) {
        // the outline of a spec would be its helpers without its tests
        boolean spec = lookup.index.webTestFiles().stream().map(Lookup::rel).anyMatch(file::equals);
        return !spec && (!topTypes(file).isEmpty() || !topWeb(file).isEmpty());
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
        Source.appendCodeCall(out, file, 1, source.readLines(file).size());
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
