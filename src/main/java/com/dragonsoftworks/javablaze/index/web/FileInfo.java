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

    /**
     * A named function, the range it covers and its parameter names ("" for a pattern). A class
     * member also names its class.
     */
    record Fn(String name, int start, int end, List<String> params, boolean member, String owner) {

        /** What callers bind to: the name, with the class in front for a member. */
        String key() {
            return owner.isEmpty() ? name : owner + "." + name;
        }

        /** The function a query row stands for ({@code span_f}, {@code name}, {@code params}). */
        static Fn of(Map<String, WebNode> row) {
            WebNode span = row.get("span_f");
            WebNode name = row.get("name");
            WebNode params = row.get("params");
            return new Fn(
                    name.text() == null ? "" : name.text(),
                    span.start(),
                    span.end(),
                    params == null ? List.of() : paramNames(params),
                    MEMBERS.contains(span.kind()),
                    "");
        }
    }

    private static final Set<String> MEMBERS =
            Set.of("method_definition", "public_field_definition");

    /** A class and the range it covers. */
    record Cls(String name, int start, int end) {}

    /** A name declared with a value, or assigned one, at an offset. */
    record Decl(String name, int at, WebNode value) {}

    /** An assignment to a name: {@code =} or {@code +=}. */
    record Assign(String name, int at, boolean plus, WebNode value) {}

    /** The functions with the class of each member filled in. */
    static List<Fn> owned(List<Fn> fns, List<Cls> classes) {
        List<Fn> out = new ArrayList<>();
        for (Fn f : fns) {
            Cls inner = null;
            for (Cls c : classes) {
                boolean in = c.start() <= f.start() && f.end() <= c.end();
                if (f.member()
                        && in
                        && (inner == null || c.end() - c.start() < inner.end() - inner.start())) {
                    inner = c;
                }
            }
            out.add(
                    inner == null
                            ? f
                            : new Fn(f.name(), f.start(), f.end(), f.params(), true, inner.name()));
        }
        return out;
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

    private List<Fn> fns = new ArrayList<>();
    private final List<Cls> classes = new ArrayList<>();
    private final List<Decl> decls = new ArrayList<>();
    private final List<Assign> assigns = new ArrayList<>();
    private final List<Decl> fields = new ArrayList<>();
    private final Set<String> assignedFields = new HashSet<>();
    private final List<WebNode> generatedPaths = new ArrayList<>();
    private final List<WebNode> generatedVerbs = new ArrayList<>();
    private final List<Fn> operations = new ArrayList<>();

    /** Instance name to its config object (null when it has none). */
    private final Map<String, @Nullable WebNode> instances = new HashMap<>();

    private boolean bodyRead;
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
            } else if (row.containsKey("gop")) {
                WebNode op = row.get("gop");
                WebNode span = row.get("gspan");
                info.operations.add(
                        new Fn(op.text(), span.start(), span.end(), List.of(), false, ""));
            } else if (row.containsKey("gverb")) {
                info.generatedVerbs.add(row.get("gverb"));
            } else if (row.containsKey("span_f")) {
                info.fns.add(Fn.of(row));
            } else if (row.containsKey("span_c")) {
                WebNode span = row.get("span_c");
                info.classes.add(new Cls(row.get("cname").text(), span.start(), span.end()));
            } else if (row.containsKey("o")) {
                info.instances.put(row.get("name").text(), row.get("config"));
            } else {
                info.clients.add(row.get("name").text());
            }
        }
        info.fns = owned(info.fns, info.classes);
        return new Scan(info, calls);
    }

    /** Reads what names hold in a file: the rows of {@link HttpRules#body}; once per file. */
    synchronized void readBody(Syntax syntax, String file, String text) {
        if (bodyRead) {
            return;
        }
        bodyRead = true;
        for (Map<String, WebNode> row : syntax.query(file, text, HttpRules.body())) {
            if (row.containsKey("ln")) {
                WebNode name = row.get("ln");
                decls.add(new Decl(name.text(), name.start(), row.get("lv")));
            } else if (row.containsKey("an")) {
                WebNode name = row.get("an");
                boolean plus = row.containsKey("pv");
                assigns.add(
                        new Assign(name.text(), name.start(), plus, row.get(plus ? "pv" : "av")));
            } else if (row.containsKey("fd")) {
                WebNode name = row.get("fd");
                fields.add(new Decl(name.text(), name.start(), row.get("fv")));
            } else if (row.containsKey("fa")) {
                assignedFields.add(row.get("fa").text());
            }
        }
    }

    /** A generated method: its operation name, path node and the verb node found beside it. */
    record Generated(String operation, WebNode path, WebNode verb) {}

    /**
     * The generated methods of this file: a {@code localVarPath} and a {@code method} in one
     * function.
     */
    List<Generated> generated() {
        List<Generated> out = new ArrayList<>();
        for (WebNode path : generatedPaths) {
            Fn around = enclosing(operations, path.start());
            generatedVerbs.stream()
                    .filter(v ->
                            around != null
                                    && Objects.equals(enclosing(operations, v.start()), around))
                    .findFirst()
                    .ifPresent(v -> out.add(new Generated(around.name(), path, v)));
        }
        return out;
    }

    /** The one class member with this name, or null when none or several. */
    @Nullable Fn classMethod(String name) {
        List<Fn> hits =
                fns.stream().filter(f -> !f.owner().isEmpty() && f.name().equals(name)).toList();
        return hits.size() == 1 ? hits.get(0) : null;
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

    /** The text of the one top-level function of a name, or null when none or several have it. */
    @Nullable String textOf(String name, String text) {
        List<Fn> named =
                fns.stream().filter(f -> f.owner().isEmpty() && f.name().equals(name)).toList();
        if (named.size() != 1) {
            return null;
        }
        // the parser counts bytes
        byte[] all = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Fn f = named.getFirst();
        return new String(
                all, f.start(), f.end() - f.start(), java.nio.charset.StandardCharsets.UTF_8);
    }

    /** The values declared for a name inside a function. */
    List<WebNode> declared(String name, Fn around) {
        return decls.stream()
                .filter(d -> d.name().equals(name) && inside(around, d.at()))
                .map(Decl::value)
                .toList();
    }

    /** The assignments to a name inside a function. */
    List<Assign> assigned(String name, Fn around) {
        return assigns.stream()
                .filter(a -> a.name().equals(name) && inside(around, a.at()))
                .toList();
    }

    /** The value of the one field of the class around {@code at}, or null when not exactly one. */
    @Nullable WebNode field(String name, int at) {
        Cls in = null;
        for (Cls c : classes) {
            if (c.start() <= at && at < c.end() && (in == null || c.start() > in.start())) {
                in = c;
            }
        }
        if (in == null || assignedFields.contains(name)) {
            return null;
        }
        List<WebNode> hits = new ArrayList<>();
        for (Decl d : fields) {
            if (d.name().equals(name) && in.start() <= d.at() && d.at() < in.end()) {
                hits.add(d.value());
            }
        }
        return hits.size() == 1 ? hits.get(0) : null;
    }

    private static boolean inside(Fn fn, int at) {
        return fn.start() <= at && at < fn.end();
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
