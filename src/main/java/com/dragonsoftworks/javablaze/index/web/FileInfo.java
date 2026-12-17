package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.HttpRules;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** What a web file declares that its requests need: functions, axios instances, client names. */
final class FileInfo {

    /** A named function, the range it covers and its parameter names ("" for a pattern). */
    record Fn(String name, int start, int end, List<String> params) {

        /** The function a query row stands for ({@code span_f}, {@code name}, {@code params}). */
        static Fn of(Map<String, WebNode> row) {
            WebNode span = row.get("span_f");
            WebNode name = row.get("name");
            WebNode params = row.get("params");
            return new Fn(
                    name.text() == null ? "" : name.text(),
                    span.start(),
                    span.end(),
                    params == null ? List.of() : paramNames(params));
        }
    }

    /** The parameter names a parameter list or a lone parameter declares, "" for a pattern. */
    static List<String> paramNames(WebNode params) {
        if ("identifier".equals(params.kind())) {
            return List.of(params.text());
        }
        List<String> out = new ArrayList<>();
        for (WebNode p : params.children()) {
            if (p.named() && !"comment".equals(p.kind())) {
                WebNode pattern = p.child("pattern");
                WebNode id = pattern == null ? p : pattern;
                out.add("identifier".equals(id.kind()) ? id.text() : "");
            }
        }
        return out;
    }

    private final List<Fn> fns = new ArrayList<>();
    private final List<WebNode> generatedPaths = new ArrayList<>();
    private final List<WebNode> generatedVerbs = new ArrayList<>();

    /** Instance name to its config object (null when it has none). */
    private final Map<String, @Nullable WebNode> instances = new HashMap<>();

    private final Set<String> clients = new HashSet<>();

    private FileInfo() {}

    /** A file read once: what it declares, and the calls that may send a request. */
    record Scan(FileInfo info, List<Map<String, WebNode>> calls) {}

    static Scan read(Syntax syntax, String file, String text) {
        FileInfo info = new FileInfo();
        Syntax.Lang lang = Syntax.langOf(file);
        List<Map<String, WebNode>> calls = new ArrayList<>();
        if (lang == null || lang == Syntax.Lang.HTML) {
            return new Scan(info, calls);
        }
        for (Map<String, WebNode> row : syntax.query(file, text, HttpRules.scan())) {
            if (row.containsKey("url")) {
                calls.add(row);
            } else if (row.containsKey("gurl")) {
                info.generatedPaths.add(row.get("gurl"));
            } else if (row.containsKey("gverb")) {
                info.generatedVerbs.add(row.get("gverb"));
            } else if (row.containsKey("span_f")) {
                info.fns.add(Fn.of(row));
            } else if (row.containsKey("o")) {
                info.instances.put(row.get("name").text(), row.get("config"));
            } else {
                info.clients.add(row.get("name").text());
            }
        }
        return new Scan(info, calls);
    }

    /** A generated method's path node and the verb node found in the same function. */
    record Generated(WebNode path, WebNode verb) {}

    /**
     * The generated methods of this file: a {@code localVarPath} and a {@code method} in one
     * function.
     */
    List<Generated> generated() {
        List<Generated> out = new ArrayList<>();
        for (WebNode path : generatedPaths) {
            Fn around = enclosing(path.start());
            generatedVerbs.stream()
                    .filter(v -> around != null && Objects.equals(enclosing(v.start()), around))
                    .findFirst()
                    .ifPresent(v -> out.add(new Generated(path, v)));
        }
        return out;
    }

    /** The innermost named function around a byte offset, or null. */
    @Nullable Fn enclosing(int offset) {
        return enclosing(fns, offset);
    }

    /** The innermost named function among {@code fns} around a byte offset, or null. */
    static @Nullable Fn enclosing(List<Fn> fns, int offset) {
        Fn best = null;
        for (Fn f : fns) {
            if (f.start() <= offset
                    && offset < f.end()
                    && !f.name().isEmpty()
                    && (best == null || f.end() - f.start() < best.end() - best.start())) {
                best = f;
            }
        }
        return best;
    }

    /** The name of the innermost named function around an offset, "" when none. */
    String functionAt(int offset) {
        return Optional.ofNullable(enclosing(offset)).map(Fn::name).orElse("");
    }

    boolean hasAnyInstance() {
        return !instances.isEmpty();
    }

    Set<String> instanceNames() {
        return instances.keySet();
    }

    boolean hasInstance(String name) {
        return instances.containsKey(name);
    }

    @Nullable WebNode instanceConfig(String name) {
        return instances.get(name);
    }

    boolean isClient(String name) {
        return clients.contains(name);
    }
}
