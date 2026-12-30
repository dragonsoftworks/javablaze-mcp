package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.HttpRules;

import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** What a web file declares that its requests need: functions, axios instances, client names. */
final class FileInfo {

    /**
     * A named function, the range it covers, its parameter names ("" for a pattern) and the
     * defaults by parameter position. A class member also names its class.
     */
    record Fn(
            String name,
            int start,
            int end,
            List<String> params,
            Map<Integer, WebNode> defaults,
            boolean member,
            String owner) {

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
                    params == null ? Map.of() : paramDefaults(params),
                    MEMBERS.contains(span.kind()),
                    "");
        }
    }

    private static final Set<String> MEMBERS =
            Set.of("method_definition", "public_field_definition");

    private static final Set<String> FUNCTIONS =
            Set.of("arrow_function", "function_expression", "method_definition");

    /** A class and the range it covers. */
    record Cls(String name, int start, int end, boolean isAbstract) {

        /** The class a query row stands for ({@code span_c}, {@code cname}). */
        static Cls of(Map<String, WebNode> row) {
            WebNode span = row.get("span_c");
            return new Cls(
                    row.get("cname").text(),
                    span.start(),
                    span.end(),
                    "abstract_class_declaration".equals(span.kind()));
        }
    }

    /** A function by its parameters, their defaults and the one expression it returns. */
    record Function(List<String> params, Map<Integer, WebNode> defaults, @Nullable WebNode body) {}

    /** A small function declared under a name at an offset. */
    private record Named(String name, int at, Function function) {}

    /** A name declared with a value, or assigned one, at an offset. */
    record Decl(String name, int at, WebNode value) {}

    /** An assignment to a name: {@code =} or {@code +=}. */
    record Assign(String name, int at, boolean plus, WebNode value) {}

    /** An axios instance declared at an offset, and its config object (null when it has none). */
    record Instance(String name, int at, @Nullable WebNode config) {}

    /** A name typed as an angular or axios client: a class field, or a parameter. */
    private record Client(String name, int at, boolean field, String type) {}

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
                            : new Fn(
                                    f.name(),
                                    f.start(),
                                    f.end(),
                                    f.params(),
                                    f.defaults(),
                                    true,
                                    inner.name()));
        }
        return out;
    }

    /** The parameter names a parameter list or a lone parameter declares, "" for a pattern. */
    static List<String> paramNames(WebNode params) {
        if ("identifier".equals(params.kind())) {
            return List.of(params.text());
        }
        List<String> out = new ArrayList<>();
        for (WebNode p : named(params)) {
            WebNode pattern = p.child("pattern");
            WebNode id = pattern == null ? p : pattern;
            out.add("identifier".equals(id.kind()) ? id.text() : "");
        }
        return out;
    }

    /** The named nodes of a list or block, comments left out. */
    static List<WebNode> named(WebNode node) {
        return node.children().stream()
                .filter(c -> c.named() && !"comment".equals(c.kind()))
                .toList();
    }

    /** Whether a value is a function that {@link #function} reads. */
    static boolean isFunction(WebNode value) {
        return FUNCTIONS.contains(value.kind());
    }

    /** The function a value is, or null. */
    static @Nullable Function function(WebNode value) {
        if (!isFunction(value)) {
            return null;
        }
        WebNode params = value.child("parameters");
        WebNode given = params == null ? value.child("parameter") : params;
        return new Function(
                given == null ? List.of() : paramNames(given),
                given == null ? Map.of() : paramDefaults(given),
                returned(value.child("body")));
    }

    /**
     * The one expression a function body returns, after nothing but constants; null when it does
     * anything else.
     */
    static @Nullable WebNode returned(@Nullable WebNode body) {
        if (body == null || !"statement_block".equals(body.kind())) {
            return body;
        }
        List<WebNode> rest =
                named(body).stream().filter(s -> !"lexical_declaration".equals(s.kind())).toList();
        if (rest.size() != 1 || !"return_statement".equals(rest.get(0).kind())) {
            return null;
        }
        List<WebNode> value = named(rest.get(0));
        return value.size() == 1 ? value.get(0) : null;
    }

    /** The default value of each parameter of a list that states one. */
    static Map<Integer, WebNode> paramDefaults(WebNode params) {
        List<WebNode> all = named(params);
        Map<Integer, WebNode> out = new HashMap<>();
        for (int i = 0; i < all.size(); i++) {
            WebNode value = all.get(i).child("value");
            if (value != null) {
                out.put(i, value);
            }
        }
        return out;
    }

    private List<Fn> fns = new ArrayList<>();
    private final List<Cls> classes = new ArrayList<>();
    private final List<Decl> decls = new ArrayList<>();
    private final List<Assign> assigns = new ArrayList<>();
    private final Map<Integer, WebNode> steps = new HashMap<>();
    private final Map<Integer, String> unset = new HashMap<>();
    private final List<Decl> objects = new ArrayList<>();
    private final List<Named> functions = new ArrayList<>();
    private final List<WebNode> generatedPaths = new ArrayList<>();
    private final List<WebNode> generatedVerbs = new ArrayList<>();
    private final List<Fn> operations = new ArrayList<>();

    private final List<Instance> instances = new ArrayList<>();
    private final List<Client> clients = new ArrayList<>();

    private final String file;
    private final String text;
    private final Syntax syntax;
    private boolean bodyRead;
    private final Supplier<Scopes> scopes;

    private FileInfo(Syntax syntax, String file, String text) {
        this.syntax = syntax;
        this.file = file;
        this.text = text;
        // read only when a name needs to be told apart
        AtomicReference<@Nullable Scopes> read = new AtomicReference<>();
        this.scopes = () -> read.updateAndGet(s -> s != null ? s : Scopes.of(syntax, file, text));
    }

    /** A file read once: what it declares, and the calls that may send a request. */
    record Scan(FileInfo info, List<Map<String, WebNode>> calls) {}

    static Scan read(Syntax syntax, String file, String text) {
        FileInfo info = new FileInfo(syntax, file, text);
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
                WebNode span = row.get("span_g");
                info.operations.add(
                        new Fn(
                                op.text(),
                                span.start(),
                                span.end(),
                                List.of(),
                                Map.of(),
                                false,
                                ""));
            } else if (row.containsKey("gverb")) {
                info.generatedVerbs.add(row.get("gverb"));
            } else if (row.containsKey("span_f")) {
                info.fns.add(Fn.of(row));
            } else if (row.containsKey("span_c")) {
                info.classes.add(Cls.of(row));
            } else {
                info.receiver(row);
            }
        }
        info.fns = owned(info.fns, info.classes);
        return new Scan(info, calls);
    }

    /** An axios instance ({@code o}) or a name typed as the client. */
    private void receiver(Map<String, WebNode> row) {
        WebNode name = row.get("name");
        if (row.containsKey("anon")) {
            int at = row.get("anon").start();
            instances.add(new Instance(FileFacts.DEFAULT, at, row.get("config")));
        } else if (row.containsKey("o")) {
            instances.add(new Instance(name.text(), name.start(), row.get("config")));
        } else {
            boolean field = !"identifier".equals(name.kind());
            clients.add(new Client(name.text(), name.start(), field, row.get("t").text()));
        }
    }

    /** Reads what names hold in a file: the rows of {@link HttpRules#body}; once per file. */
    private synchronized void readBody() {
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
            } else if (row.containsKey("dn")) {
                steps.put(row.get("dn").start(), row.get("span_d"));
            } else if (row.containsKey("un")) {
                unset.put(row.get("un").start(), row.get("un").text());
            } else if (row.containsKey("on")) {
                WebNode name = row.get("on");
                objects.add(new Decl(name.text(), name.start(), row.get("ov")));
            } else if (row.containsKey("tn")) {
                WebNode name = row.get("tn");
                Function made =
                        new Function(
                                paramNames(row.get("tp")),
                                paramDefaults(row.get("tp")),
                                returned(row.get("tb")));
                functions.add(new Named(name.text(), name.start(), made));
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

    /** The innermost named function around another one, or null. */
    static @Nullable Fn outer(List<Fn> fns, Fn inner) {
        List<Fn> around =
                fns.stream()
                        .filter(f -> f.start() < inner.start() && inner.end() <= f.end())
                        .toList();
        return enclosing(around, inner.start());
    }

    List<Fn> functions() {
        return fns;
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
        byte[] all = text.getBytes(StandardCharsets.UTF_8);
        Fn f = named.getFirst();
        return new String(all, f.start(), f.end() - f.start(), StandardCharsets.UTF_8);
    }

    /** Which declaration a name of this file means where it is used. */
    Scopes scopes() {
        return Objects.requireNonNull(scopes.get());
    }

    /** The values declared for what a name means at a use. */
    List<Decl> declared(String name, int use) {
        readBody();
        return seen(decls, name, use);
    }

    /** The top-level constant declared with the value at an offset, or null. */
    @Nullable String madeAt(int value) {
        readBody();
        List<String> names =
                decls.stream()
                        .filter(d -> d.value().start() == value)
                        .map(Decl::name)
                        .filter(n -> !scopes().local(n, value))
                        .toList();
        return names.isEmpty() ? null : names.get(0);
    }

    private List<Decl> seen(List<Decl> all, String name, int use) {
        return all.stream()
                .filter(d -> d.name().equals(name) && scopes().sees(name, d.at(), use))
                .toList();
    }

    /** The one object literal a name means at a use, or null. */
    @Nullable Decl object(String name, int use) {
        readBody();
        List<Decl> hits = seen(objects, name, use);
        return hits.size() == 1 ? hits.get(0) : null;
    }

    /** The one function a name means at a use, or null. */
    @Nullable Function function(String name, int use) {
        readBody();
        List<Function> hits =
                functions.stream()
                        .filter(f -> f.name().equals(name) && scopes().sees(name, f.at(), use))
                        .map(Named::function)
                        .toList();
        return hits.size() == 1 ? hits.get(0) : null;
    }

    /** Where the one declaration without a value a name means at a use stands, or -1. */
    int unset(String name, int use) {
        readBody();
        List<Integer> hits =
                unset.entrySet().stream()
                        .filter(u -> u.getValue().equals(name))
                        .map(Map.Entry::getKey)
                        .filter(at -> scopes().sees(name, at, use))
                        .toList();
        return hits.size() == 1 ? hits.get(0) : -1;
    }

    /** Whether an assignment always runs before a use after it: a step of a block around both. */
    boolean always(Assign assign, int use) {
        WebNode block = steps.get(assign.at());
        return block != null && block.start() <= use && use < block.end();
    }

    /** The assignments to the name declared at an offset, in order. */
    List<Assign> assigned(String name, int declared) {
        readBody();
        return assigns.stream()
                .filter(a -> a.name().equals(name) && scopes().sees(name, declared, a.at()))
                .sorted(Comparator.comparingInt(Assign::at))
                .toList();
    }

    /** The innermost class of this file around an offset, or null. */
    @Nullable Cls classAt(int at) {
        return classAt(classes, at);
    }

    /** The innermost class around an offset, or null. */
    static @Nullable Cls classAt(List<Cls> classes, int at) {
        Cls in = null;
        for (Cls c : classes) {
            if (c.start() <= at && at < c.end() && (in == null || c.start() > in.start())) {
                in = c;
            }
        }
        return in;
    }

    boolean hasAnyInstance() {
        return !instances.isEmpty();
    }

    /** The names of the instances; one that is only the default export has none. */
    Set<String> instanceNames() {
        return instances.stream()
                .map(Instance::name)
                .filter(n -> !FileFacts.DEFAULT.equals(n))
                .collect(Collectors.toSet());
    }

    /** The instance a name means at a use, or null. */
    @Nullable Instance instance(String name, int use) {
        List<Instance> seen =
                instances.stream()
                        .filter(i -> i.name().equals(name) && scopes().sees(name, i.at(), use))
                        .toList();
        return seen.isEmpty() ? null : seen.get(0);
    }

    /** The instance declared at the top level under a name, what an import of it gets. */
    @Nullable Instance topInstance(String name) {
        return instance(name, -1);
    }

    /** The client type the class at an offset states for its field of a name, or null. */
    @Nullable String clientField(String name, int at) {
        Cls in = classAt(classes, at);
        List<String> types =
                clients.stream()
                        .filter(c -> in != null && in.start() <= c.at() && c.at() < in.end())
                        .filter(c -> c.name().equals(name))
                        .map(Client::type)
                        .toList();
        return types.isEmpty() ? null : types.get(0);
    }

    /** The client type of a parameter or injected name that a use at an offset means, or null. */
    @Nullable String clientName(String name, int use) {
        for (Client c : clients) {
            if (!c.field() && c.name().equals(name) && scopes().sees(name, c.at(), use)) {
                return c.type();
            }
        }
        return null;
    }
}
