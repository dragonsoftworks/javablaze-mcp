package com.dragonsoftworks.javablaze.index.web.ts;

import com.dragonsoftworks.javablaze.index.web.ts.Project.Symbol;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What an expression is, read from declarations: annotations, initializers, returns, and the few
 * library calls {@link Library} names. What it cannot read is null, never a guess.
 */
final class Types {

    private static final Map<String, Ty> NO_ENV = Map.of();
    private static final int DEPTH = 12;

    private final Project project;

    Types(Project project) {
        this.project = project;
    }

    // ---- expressions

    @Nullable Ty of(@Nullable Node e) {
        if (e == null) {
            return null;
        }
        if (e.typed) {
            return e.type;
        }
        if (e.busy) {
            return null;
        }
        e.busy = true;
        try {
            e.type = read(e);
            e.typed = true;
            return e.type;
        } finally {
            e.busy = false;
        }
    }

    private @Nullable Ty read(Node e) {
        return switch (e.kind) {
            case "identifier", "shorthand_property_identifier" -> name(e, e.text);
            case "this" -> self(e);
            case "super" -> {
                Node c = Scopes.self(e);
                Base b = c == null ? null : base(c, NO_ENV);
                yield b == null ? null : new Ty.Inst(b.decl(), b.args());
            }
            case "member_expression" -> {
                Node p = e.get("property");
                yield p == null ? null : member(of(e.get("object")), p.text);
            }
            case "subscript_expression" -> {
                Ty o = of(e.get("object"));
                Node i = e.get("index");
                String key = i == null ? null : i.string();
                yield key != null ? member(o, key) : element(o, i);
            }
            case "call_expression" -> call(e);
            case "new_expression" -> created(e);
            case "await_expression" -> unwrap(of(e.first()), "Promise");
            case "parenthesized_expression", "non_null_expression" -> of(e.first());
            case "sequence_expression" -> sequence(e);
            case "as_expression" -> {
                List<Node> p = e.parts();
                yield p.size() < 2 ? of(e.first()) : type(p.get(1), NO_ENV);
            }
            case "satisfies_expression" -> of(e.first());
            case "ternary_expression" -> union(of(e.get("consequence")), of(e.get("alternative")));
            case "binary_expression" -> binary(e);
            case "assignment_expression" -> of(e.get("right"));
            case "object" -> new Ty.Obj(e, NO_ENV);
            case "array" -> array(e);
            case "arrow_function",
                    "function_expression",
                    "function_declaration",
                    "generator_function_declaration" ->
                    new Ty.Fn(e, NO_ENV);
            case "class", "class_declaration", "abstract_class_declaration" -> new Ty.Stat(e);
            case "string", "template_string" -> ext("string");
            case "number" -> ext("number");
            case "true", "false" -> ext("boolean");
            default -> null;
        };
    }

    static Ty ext(String name, Ty... args) {
        List<Ty> a = new ArrayList<>(args.length);
        for (Ty t : args) {
            a.add(t);
        }
        return new Ty.Ext(name, a);
    }

    private @Nullable Ty self(Node e) {
        Node c = Scopes.self(e);
        return c == null ? null : new Ty.Inst(c, List.of());
    }

    private @Nullable Ty sequence(Node e) {
        List<Node> p = e.parts();
        Ty t = p.isEmpty() ? null : of(p.get(0));
        for (Node n : p) {
            // a template pipe, as Template writes it
            if (n.is("identifier") && n.text.startsWith(Template.PIPE)) {
                String pipe = n.text.substring(Template.PIPE.length());
                t =
                        "async".equals(pipe)
                                ? unwrap(unwrap(t, "Observable"), "Promise")
                                : "slice".equals(pipe) ? t : null;
            }
        }
        return t;
    }

    private @Nullable Ty binary(Node e) {
        Node op = e.get("operator");
        String o = op == null ? "" : op.kind;
        if ("??".equals(o) || "||".equals(o)) {
            return union(of(e.get("left")), of(e.get("right")));
        }
        if ("&&".equals(o)) {
            return of(e.get("right"));
        }
        return "+".equals(o) ? null : ext("boolean");
    }

    private @Nullable Ty array(Node e) {
        List<Ty> all = new ArrayList<>();
        Ty one = null;
        for (Node n : e.parts()) {
            Ty t = n.is("spread_element") ? element(of(n.first()), null) : of(n);
            all.add(t);
            one = union(one, t);
        }
        return new Ty.Ext("Array", listOf(one));
    }

    private static List<Ty> listOf(@Nullable Ty t) {
        List<Ty> out = new ArrayList<>(1);
        out.add(t);
        return out;
    }

    static @Nullable Ty union(@Nullable Ty a, @Nullable Ty b) {
        if (a == null || a.equals(b)) {
            return b;
        }
        if (b == null) {
            return a;
        }
        Set<Ty> all = new LinkedHashSet<>();
        for (Ty t : List.of(a, b)) {
            if (t instanceof Ty.Union u) {
                all.addAll(u.of());
            } else {
                all.add(t);
            }
        }
        return all.size() > 12 ? null : new Ty.Union(List.copyOf(all));
    }

    /** The declaration nodes a value name reaches, local first. */
    private @Nullable Ty name(Node at, String name) {
        Node local = Scopes.local(at, name);
        if (local != null) {
            Ty known = declared(local, NO_ENV);
            Node narrowed = known == null || known instanceof Ty.Union ? narrowed(at, name) : null;
            return narrowed == null ? known : instance(of(narrowed));
        }
        Source s = at.source;
        if (s.component != null) {
            Ty ref = s.refs.get(name);
            return ref != null ? ref : member(new Ty.Inst(s.component, List.of()), name);
        }
        return value(project.top(s, name));
    }

    /** The class an {@code instanceof} around or before a node proves a name to be, or null. */
    private static @Nullable Node narrowed(Node at, String name) {
        Node below = at;
        for (Node n = at.parent; n != null && !n.is(Scopes.FUNCTIONS); below = n, n = n.parent) {
            Node test = null;
            if (n.is("binary_expression") && n.of("&&") != null && below == n.get("right")) {
                test = n.get("left");
            } else if (n.is("if_statement", "ternary_expression")
                    && below == n.get("consequence")) {
                test = n.get("condition");
            }
            Node c = test == null ? null : proved(test, name);
            if (c != null) {
                return c;
            }
            if (n.is("statement_block")) {
                // if (!(e instanceof X)) return;
                for (Node s : n.children) {
                    if (s == below) {
                        break;
                    }
                    Node not =
                            s.is("if_statement") && leaves(s.get("consequence"))
                                    ? s.get("condition").first()
                                    : null;
                    c =
                            not != null && not.is("unary_expression") && not.of("!") != null
                                    ? proved(not.get("argument"), name)
                                    : null;
                    if (c != null) {
                        return c;
                    }
                }
            }
        }
        return null;
    }

    private static boolean leaves(Node s) {
        Node last =
                s.is("statement_block") && !s.parts().isEmpty()
                        ? s.parts().get(s.parts().size() - 1)
                        : s;
        return last.is(
                "return_statement", "throw_statement", "continue_statement", "break_statement");
    }

    /** The class {@code name instanceof X} names in a test, alone or in a chain of {@code &&}. */
    private static @Nullable Node proved(Node test, String name) {
        if (test.is("parenthesized_expression")) {
            return proved(test.first(), name);
        }
        if (!test.is("binary_expression")) {
            return null;
        }
        if (test.of("&&") != null) {
            Node left = proved(test.get("left"), name);
            return left != null ? left : proved(test.get("right"), name);
        }
        return test.of("instanceof") != null && test.get("left").text.equals(name)
                ? test.get("right")
                : null;
    }

    private @Nullable Ty value(@Nullable Symbol s) {
        if (s == null) {
            return null;
        }
        if ("*".equals(s.name())) {
            return s.library() ? null : new Ty.Module(s.file());
        }
        if (s.library()) {
            return ext("library:" + s.name());
        }
        for (Node d : project.decls(s)) {
            if (!d.is("interface_declaration", "type_alias_declaration")) {
                return declared(d, NO_ENV);
            }
        }
        return null;
    }

    /** What a declaration holds as a value. */
    private @Nullable Ty declared(Node d, Map<String, Ty> env) {
        return switch (d.kind) {
            case "identifier", "shorthand_property_identifier_pattern" -> pattern(d);
            case "enum_declaration" -> new Ty.Stat(d);
            case "function_signature" -> new Ty.Fn(d, env);
            default ->
                    d.is(Scopes.CLASSES)
                            ? new Ty.Stat(d)
                            : d.is(Scopes.FUNCTIONS) ? new Ty.Fn(d, env) : of(d);
        };
    }

    // ---- patterns

    /** The type of a pattern or of a name inside one. */
    @Nullable Ty pattern(Node p) {
        if (p.typed) {
            return p.type;
        }
        if (p.busy) {
            return null;
        }
        p.busy = true;
        try {
            p.type = readPattern(p);
            p.typed = true;
            return p.type;
        } finally {
            p.busy = false;
        }
    }

    private @Nullable Ty readPattern(Node p) {
        Node up = p.parent;
        if (up == null) {
            return null;
        }
        switch (up.kind) {
            case "object_pattern":
                if (p.is("rest_pattern")) {
                    return pattern(up);
                }
                Node name = p.is("object_assignment_pattern") ? p.get("left") : p;
                return name.is("shorthand_property_identifier_pattern")
                        ? member(pattern(up), name.text)
                        : null;
            case "pair_pattern":
                return member(pattern(up.parent), Scopes.nameText(up.get("key")));
            case "object_assignment_pattern", "assignment_pattern":
                return up.parent.is("pair_pattern", "array_pattern")
                        ? pattern(up)
                        : union(pattern(up), of(up.get("right")));
            case "array_pattern":
                Ty all = pattern(up);
                int at = up.parts().indexOf(p);
                if (all instanceof Ty.Tuple t) {
                    return at < t.of().size() ? t.of().get(at) : null;
                }
                return p.is("rest_pattern") ? all : element(all, null);
            case "rest_pattern":
                return pattern(up);
            case "required_parameter", "optional_parameter":
                if (up.get("type") != null) {
                    return type(up.get("type"), NO_ENV);
                }
                return up.get("value") != null ? of(up.get("value")) : parameter(up);
            case "variable_declarator":
                return up.get("type") != null ? type(up.get("type"), NO_ENV) : of(up.get("value"));
            case "for_in_statement":
                return up.of("in") != null ? ext("string") : element(of(up.get("right")), null);
            case "arrow_function":
                return parameter(p);
            default:
                return null;
        }
    }

    /** The type a parameter without its own takes from where its function stands. */
    private @Nullable Ty parameter(Node p) {
        Node fn = p.is("identifier") ? p.parent : p.parent.parent;
        int at = p.is("identifier") ? 0 : Scopes.parameters(fn).indexOf(p);
        return parameterOf(expected(fn), at);
    }

    private @Nullable Ty parameterOf(@Nullable Ty f, int at) {
        if (f instanceof Ty.Union u) {
            Ty out = null;
            for (Ty t : u.of()) {
                out = union(out, parameterOf(t, at));
            }
            return out;
        }
        if (f instanceof Ty.Callback c) {
            return at >= 0 && at < c.params().size() ? c.params().get(at) : null;
        }
        if (f instanceof Ty.Fn g) {
            List<Node> ps = Scopes.parameters(g.node());
            if (at >= 0 && at < ps.size() && ps.get(at).get("type") != null) {
                return type(ps.get(at).get("type"), g.env());
            }
        }
        return null;
    }

    // ---- what a place wants

    /** The type the place of an expression asks for, or null. */
    @Nullable Ty expected(Node e) {
        Node up = e.parent;
        if (up == null) {
            return null;
        }
        switch (up.kind) {
            case "arguments":
                return argument(up.parent, up.parts().indexOf(e));
            case "pair":
                return "value".equals(e.field)
                        ? member(expected(up.parent), Scopes.nameText(up.get("key")))
                        : null;
            case "array":
                return element(expected(up), null);
            case "variable_declarator",
            "public_field_definition",
            "required_parameter",
            "optional_parameter":
                return up.get("type") == null ? null : type(up.get("type"), NO_ENV);
            case "parenthesized_expression", "non_null_expression", "ternary_expression":
                return "condition".equals(e.field) ? null : expected(up);
            case "binary_expression":
                return "right".equals(e.field) || up.get("operator").is("??", "||")
                        ? expected(up)
                        : null;
            case "as_expression", "satisfies_expression":
                List<Node> p = up.parts();
                return p.size() < 2 ? null : type(p.get(1), NO_ENV);
            case "return_statement":
                Node f = Scopes.around(up, Scopes.FUNCTIONS);
                return f == null ? null : wanted(f);
            case "arrow_function":
                return "body".equals(e.field) ? wanted(up) : null;
            case "assignment_expression":
                return "right".equals(e.field) ? of(up.get("left")) : null;
            case "spread_element":
                return null;
            default:
                return null;
        }
    }

    /** What a function is to return: its own annotation, or what its place wants. */
    private @Nullable Ty wanted(Node f) {
        boolean async = f.of("async") != null;
        Ty out;
        if (f.get("return_type") != null) {
            out = type(f.get("return_type"), NO_ENV);
        } else if (f.is("arrow_function", "function_expression")
                && expected(f) instanceof Ty.Fn g
                && g.node().get("return_type") != null) {
            out = type(g.node().get("return_type"), g.env());
        } else {
            return null;
        }
        return async ? unwrap(out, "Promise") : out;
    }

    private @Nullable Ty argument(@Nullable Node call, int at) {
        if (call == null || at < 0) {
            return null;
        }
        Node fn = call.is("new_expression") ? call.get("constructor") : call.get("function");
        if (fn == null) {
            return null;
        }
        List<Node> args = arguments(call);
        if (call.is("new_expression")) {
            if (of(fn) instanceof Ty.Stat s) {
                List<Node> ctor = Scopes.members(s.decl(), "constructor");
                return ctor.isEmpty()
                        ? null
                        : parameterOf(new Ty.Fn(ctor.get(ctor.size() - 1), NO_ENV), at);
            }
            return null;
        }
        if (fn.is("member_expression")) {
            Ty o = of(fn.get("object"));
            Ty known = Library.argument(this, o, fn.get("property").text, call, args, at);
            if (known != null) {
                return known;
            }
        }
        // rxjs: an operator inside pipe(...) gets what the operator before it gives
        Ty op = operator(call, at);
        if (op != null) {
            return op;
        }
        Ty f = of(fn);
        if (f instanceof Ty.Ext e && e.name().startsWith("library:")) {
            return Library.libraryArgument(this, e.name().substring(8), call, args, at);
        }
        if (f instanceof Ty.Ext e && "Signal".equals(e.name())) {
            return null;
        }
        if (f instanceof Ty.Fn g) {
            Node best = overload(g.node(), args.size());
            return parameterOf(new Ty.Fn(best, bind(best, g.env(), call, args, args.get(at))), at);
        }
        return null;
    }

    private @Nullable Ty operator(Node call, int at) {
        Node list = call.parent;
        Node outer = list != null && list.is("arguments") ? list.parent : null;
        Node fn = outer == null ? null : outer.get("function");
        if (fn == null || !fn.is("member_expression") || !"pipe".equals(fn.get("property").text)) {
            return null;
        }
        if (!(of(fn.get("object")) instanceof Ty.Ext o) || !"Observable".equals(o.name())) {
            return null;
        }
        Ty in = stage(o, arguments(outer), arguments(outer).indexOf(call));
        return in instanceof Ty.Ext i ? new Ty.Callback(listOf(i.arg(0))) : null;
    }

    /** What an observable is after the first operators of a pipe. */
    private Ty stage(Ty.Ext source, List<Node> operators, int until) {
        Ty now = source;
        for (int i = 0; i < until; i++) {
            Node op = operators.get(i);
            Node f = op.is("call_expression") ? op.get("function") : null;
            now =
                    f == null || !f.is("identifier")
                            ? ext("Observable", (Ty) null)
                            : Library.operator(this, now, f.text, arguments(op));
        }
        return now;
    }

    static List<Node> arguments(Node call) {
        Node a = call.get("arguments");
        return a == null ? List.of() : a.parts();
    }

    // ---- calls

    private @Nullable Ty created(Node e) {
        Node c = e.get("constructor");
        Ty t = of(c);
        List<Ty> args = typeArguments(e);
        if (t instanceof Ty.Stat s) {
            return new Ty.Inst(s.decl(), args);
        }
        if (c == null) {
            return null;
        }
        String name =
                c.is("identifier")
                        ? c.text
                        : c.is("member_expression") ? c.get("property").text : "";
        return name.isEmpty() ? null : Library.created(this, name, args, arguments(e));
    }

    List<Ty> typeArguments(Node call) {
        Node a = call.get("type_arguments");
        List<Ty> out = new ArrayList<>();
        if (a != null) {
            a.parts().forEach(p -> out.add(type(p, NO_ENV)));
        }
        return out;
    }

    private @Nullable Ty call(Node e) {
        Node fn = e.get("function");
        if (fn == null) {
            return null;
        }
        List<Node> args = arguments(e);
        if (fn.is("import")) {
            String spec = args.isEmpty() ? null : args.get(0).string();
            Symbol all = spec == null ? null : project.module(e.source.path, spec);
            return all == null ? null : ext("Promise", new Ty.Module(all.file()));
        }
        if (fn.is("member_expression")) {
            Ty o = of(fn.get("object"));
            String name = fn.get("property").text;
            if ("pipe".equals(name) && o instanceof Ty.Ext x && "Observable".equals(x.name())) {
                return stage(x, args, args.size());
            }
            Ty known = Library.call(this, o, name, e, args);
            if (known != null) {
                return known;
            }
        }
        return result(of(fn), e, args);
    }

    /** What calling a value gives. */
    private @Nullable Ty result(@Nullable Ty f, Node call, List<Node> args) {
        if (f instanceof Ty.Union u) {
            Ty out = null;
            for (Ty t : u.of()) {
                out = union(out, result(t, call, args));
            }
            return out;
        }
        if (f instanceof Ty.Ext e) {
            if ("Signal".equals(e.name())) {
                return e.arg(0);
            }
            return e.name().startsWith("library:")
                    ? Library.library(this, e.name().substring(8), call, args)
                    : null;
        }
        if (f instanceof Ty.Fn g) {
            Node best = overload(g.node(), args.size());
            return returned(new Ty.Fn(best, bind(best, g.env(), call, args, null)));
        }
        return null;
    }

    /** The overload whose return is written and whose parameters fit the count. */
    private static Node overload(Node f, int count) {
        if (f.parent == null || f.get("name") == null) {
            return f;
        }
        Node fallback = f;
        Node owner = f.parent.is("export_statement") ? f.parent.parent : f.parent;
        for (Node s : owner.children) {
            Node c = s.is("export_statement") ? s.get("declaration") : s;
            if (c == null
                    || c.get("name") == null
                    || !c.get("name").text.equals(f.get("name").text)
                    || !c.is(
                            "method_signature",
                            "function_signature",
                            "abstract_method_signature")) {
                continue;
            }
            if (Scopes.parameters(c).size() >= count) {
                return c;
            }
            fallback = c;
        }
        return fallback;
    }

    /** What a function gives back: its annotation, else its body. */
    @Nullable Ty returned(Ty.Fn f) {
        Node n = f.node();
        Node written = n.get("return_type");
        if (written != null) {
            return type(written, f.env());
        }
        Node body = n.get("body");
        if (body == null || n.busy) {
            return null;
        }
        boolean async = n.of("async") != null;
        Ty out = null;
        if (body.is("statement_block")) {
            List<Node> found = new ArrayList<>();
            returns(body, found);
            for (Node r : found) {
                out = union(out, of(r));
            }
        } else {
            out = of(body);
        }
        return async ? ext("Promise", unwrap(out, "Promise")) : out;
    }

    static void returns(Node n, List<Node> out) {
        for (Node c : n.children) {
            if (c.is("return_statement")) {
                if (c.first() != null) {
                    out.add(c.first());
                }
            } else if (!c.is(Scopes.FUNCTIONS) && !c.is(Scopes.CLASSES)) {
                returns(c, out);
            }
        }
    }

    /** What an argument gives when it is a function and called. */
    @Nullable Ty returnedBy(List<Node> args, int at) {
        return at < args.size() && of(args.get(at)) instanceof Ty.Fn f ? returned(f) : null;
    }

    // ---- type parameters

    private Map<String, Ty> bind(
            Node f, Map<String, Ty> env, Node call, List<Node> args, @Nullable Node skip) {
        Node params = f.get("type_parameters");
        if (params == null) {
            return env;
        }
        Map<String, Ty> out = new HashMap<>(env);
        List<Node> names = params.parts();
        List<Ty> given = typeArguments(call);
        if (!given.isEmpty()) {
            for (int i = 0; i < names.size() && i < given.size(); i++) {
                out.put(names.get(i).get("name").text, given.get(i));
            }
            return out;
        }
        Set<String> open = new LinkedHashSet<>();
        names.forEach(n -> open.add(n.get("name").text));
        List<Node> ps = Scopes.parameters(f);
        for (int i = 0; i < ps.size() && i < args.size(); i++) {
            Node t = ps.get(i).get("type");
            if (t != null && args.get(i) != skip) {
                unify(t, of(args.get(i)), open, out, 0);
            }
        }
        return out;
    }

    private void unify(
            @Nullable Node t, @Nullable Ty a, Set<String> open, Map<String, Ty> env, int depth) {
        if (t == null || a == null || depth > DEPTH) {
            return;
        }
        switch (t.kind) {
            case "type_annotation", "parenthesized_type", "readonly_type" ->
                    unify(t.first(), a, open, env, depth + 1);
            case "type_identifier" -> {
                if (open.contains(t.text)) {
                    env.putIfAbsent(t.text, a);
                }
            }
            case "union_type" -> t.parts().forEach(p -> unify(p, a, open, env, depth + 1));
            case "array_type" -> {
                if (a instanceof Ty.Ext e && "Array".equals(e.name())) {
                    unify(t.first(), e.arg(0), open, env, depth + 1);
                }
            }
            case "generic_type" -> {
                String name = Library.family(t.get("name").text);
                List<Node> given = t.get("type_arguments").parts();
                List<Ty> have =
                        a instanceof Ty.Ext e && e.name().equals(name)
                                ? e.args()
                                : a instanceof Ty.Inst i ? i.args() : List.of();
                for (int i = 0; i < given.size() && i < have.size(); i++) {
                    unify(given.get(i), have.get(i), open, env, depth + 1);
                }
            }
            case "function_type" -> {
                if (a instanceof Ty.Fn f) {
                    unify(t.get("return_type"), returned(f), open, env, depth + 1);
                } else if (a instanceof Ty.Ext e && "Signal".equals(e.name())) {
                    unify(t.get("return_type"), e.arg(0), open, env, depth + 1);
                }
            }
            default -> {}
        }
    }

    // ---- written types

    @Nullable Ty type(@Nullable Node t, Map<String, Ty> env) {
        return type(t, env, 0);
    }

    private @Nullable Ty type(@Nullable Node t, Map<String, Ty> env, int depth) {
        if (t == null || depth > DEPTH) {
            return null;
        }
        return switch (t.kind) {
            case "type_annotation", "parenthesized_type", "readonly_type", "asserts_annotation" ->
                    type(t.first(), env, depth + 1);
            case "predefined_type" -> {
                String k = t.children.isEmpty() ? t.text : t.children.get(0).kind;
                yield "any".equals(k) || "unknown".equals(k) || "object".equals(k) ? null : ext(k);
            }
            case "literal_type" -> {
                Node in = t.first();
                yield in == null || in.is("null", "undefined")
                        ? null
                        : ext(in.is("string") ? "string" : in.kind);
            }
            case "type_identifier" -> named(t, t.text, List.of(), env, depth);
            case "nested_type_identifier" -> nested(t, List.of(), env, depth);
            case "generic_type" -> {
                List<Ty> args = new ArrayList<>();
                Node a = t.get("type_arguments");
                if (a != null) {
                    a.parts().forEach(p -> args.add(type(p, env, depth + 1)));
                }
                Node name = t.get("name");
                if (name.is("type_identifier") && a != null) {
                    String n = name.text;
                    if ("ReturnType".equals(n) && !args.isEmpty()) {
                        yield args.get(0) instanceof Ty.Fn f ? returned(f) : null;
                    }
                }
                yield name.is("type_identifier")
                        ? named(t, name.text, args, env, depth)
                        : nested(name, args, env, depth);
            }
            case "array_type" -> new Ty.Ext("Array", listOf(type(t.first(), env, depth + 1)));
            case "tuple_type" -> {
                List<Ty> of = new ArrayList<>();
                for (Node p : t.parts()) {
                    Node in = p.get("type") != null ? p.get("type") : p;
                    of.add(type(in, env, depth + 1));
                }
                yield new Ty.Tuple(of);
            }
            case "union_type", "intersection_type" -> {
                Ty out = null;
                for (Node p : t.parts()) {
                    out = union(out, type(p, env, depth + 1));
                }
                yield out;
            }
            case "function_type" -> new Ty.Fn(t, env);
            case "object_type" -> new Ty.Obj(t, env);
            case "type_query" -> {
                Node q = t.first();
                yield q == null ? null : of(q);
            }
            case "lookup_type" -> {
                List<Node> p = t.parts();
                Ty o = p.isEmpty() ? null : type(p.get(0), env, depth + 1);
                String key = p.size() < 2 ? null : p.get(1).string();
                yield key == null ? element(o, null) : member(o, key);
            }
            case "type_predicate_annotation", "type_predicate" -> ext("boolean");
            default -> null;
        };
    }

    private @Nullable Ty nested(Node t, List<Ty> args, Map<String, Ty> env, int depth) {
        Node module = t.get("module");
        Node name = t.get("name");
        if (module == null || name == null || !module.is("identifier")) {
            return null;
        }
        Symbol m = project.top(t.source, module.text);
        if (m != null && "*".equals(m.name()) && !m.library()) {
            return symbol(project.export(m.file(), name.text), args, depth);
        }
        // Enum.MEMBER as a type
        return value(m) instanceof Ty.Stat s && s.decl().is("enum_declaration")
                ? new Ty.Inst(s.decl(), List.of())
                : null;
    }

    private @Nullable Ty named(
            Node at, String name, List<Ty> args, Map<String, Ty> env, int depth) {
        if (env.containsKey(name)) {
            return env.get(name);
        }
        Node local = Scopes.local(at, name);
        if (local != null) {
            return local.is("type_parameter")
                    ? type(constraint(local), env, depth + 1)
                    : declaredType(local, args, depth);
        }
        Symbol s = project.top(at.source, name);
        return s == null || s.library()
                ? Library.named(s == null ? name : s.name(), args)
                : symbol(s, args, depth);
    }

    private static @Nullable Node constraint(Node parameter) {
        Node c = parameter.get("constraint");
        return c == null ? null : c.first();
    }

    private @Nullable Ty symbol(@Nullable Symbol s, List<Ty> args, int depth) {
        if (s != null && s.library()) {
            return Library.named(s.name(), args);
        }
        for (Node d : project.decls(s)) {
            Ty t = declaredType(d, args, depth);
            if (t != null) {
                return t;
            }
        }
        return null;
    }

    private @Nullable Ty declaredType(Node d, List<Ty> args, int depth) {
        if (d.is(Scopes.CLASSES) || d.is("interface_declaration", "enum_declaration")) {
            return new Ty.Inst(d, args);
        }
        return d.is("type_alias_declaration")
                ? type(d.get("value"), environment(d, args), depth + 1)
                : null;
    }

    private static Map<String, Ty> environment(Node d, List<Ty> args) {
        Node params = d.get("type_parameters");
        if (params == null || args.isEmpty()) {
            return NO_ENV;
        }
        Map<String, Ty> out = new HashMap<>();
        List<Node> names = params.parts();
        for (int i = 0; i < names.size() && i < args.size(); i++) {
            out.put(names.get(i).get("name").text, args.get(i));
        }
        return out;
    }

    // ---- members

    /** A class or interface something extends, with its type arguments. */
    record Base(Node decl, List<Ty> args) {}

    private @Nullable Base base(Node c, Map<String, Ty> env) {
        List<Base> all = bases(c, env, false);
        return all.isEmpty() ? null : all.get(0);
    }

    /** What a class extends (and implements), or an interface extends. */
    List<Base> bases(Node c, Map<String, Ty> env, boolean implemented) {
        List<Base> out = new ArrayList<>();
        Node h = c.of("class_heritage");
        if (h != null) {
            Node ext = h.of("extends_clause");
            if (ext != null && of(ext.get("value")) instanceof Ty.Stat s) {
                List<Ty> args = new ArrayList<>();
                if (ext.get("type_arguments") != null) {
                    ext.get("type_arguments").parts().forEach(p -> args.add(type(p, env)));
                }
                out.add(new Base(s.decl(), args));
            }
            if (implemented && h.of("implements_clause") != null) {
                h.of("implements_clause").parts().forEach(p -> addBase(type(p, env), out));
            }
        }
        Node e = c.of("extends_type_clause");
        if (e != null) {
            e.parts().forEach(p -> addBase(type(p, env), out));
        }
        return out;
    }

    private static void addBase(@Nullable Ty t, List<Base> out) {
        if (t instanceof Ty.Inst i) {
            out.add(new Base(i.decl(), i.args()));
        }
    }

    /** A member as declared: the class, interface or object that holds it, and what binds there. */
    record Member(Node owner, List<Node> decls, Map<String, Ty> env) {}

    /** The members a name reaches on a type; several for a union. */
    List<Member> members(@Nullable Ty t, String name) {
        List<Member> out = new ArrayList<>();
        members(t, name, out, 0);
        return out;
    }

    private void members(@Nullable Ty t, String name, List<Member> out, int depth) {
        if (t == null || depth > DEPTH) {
            return;
        }
        switch (t) {
            case Ty.Union u -> u.of().forEach(x -> members(x, name, out, depth + 1));
            case Ty.Inst i ->
                    inherited(i.decl(), environment(i.decl(), i.args()), name, out, depth);
            case Ty.Stat s -> inherited(s.decl(), NO_ENV, name, out, depth);
            case Ty.Obj o -> {
                List<Node> own = Scopes.members(o.node(), name);
                if (!own.isEmpty()) {
                    out.add(new Member(o.node(), own, o.env()));
                } else if (o.node().is("object")) {
                    for (Node c : o.node().children) {
                        if (c.is("spread_element")) {
                            members(of(c.first()), name, out, depth + 1);
                        }
                    }
                }
            }
            default -> {}
        }
    }

    private void inherited(Node c, Map<String, Ty> env, String name, List<Member> out, int depth) {
        List<Node> own = Scopes.members(c, name);
        if (!own.isEmpty()) {
            out.add(new Member(c, own, env));
            return;
        }
        for (Base b : bases(c, env, false)) {
            int before = out.size();
            if (depth < DEPTH) {
                members(new Ty.Inst(b.decl(), b.args()), name, out, depth + 1);
            }
            if (out.size() > before) {
                return;
            }
        }
    }

    @Nullable Ty member(@Nullable Ty t, String name) {
        if (t == null) {
            return null;
        }
        if (t instanceof Ty.Union u) {
            Ty out = null;
            for (Ty x : u.of()) {
                out = union(out, member(x, name));
            }
            return out;
        }
        if (t instanceof Ty.Module m) {
            return value(project.export(m.file(), name));
        }
        if (t instanceof Ty.Ext e) {
            return Library.member(this, e, name);
        }
        if (t instanceof Ty.Callback) {
            // an observer object takes in its next what a plain callback takes
            return "next".equals(name) ? t : null;
        }
        Ty out = null;
        for (Member m : members(t, name)) {
            out = union(out, memberType(m));
        }
        return out;
    }

    private @Nullable Ty memberType(Member m) {
        Node d = m.decls().get(0);
        switch (d.kind) {
            case "method_definition", "method_signature", "abstract_method_signature":
                Ty.Fn f = new Ty.Fn(d, m.env());
                return d.of("get") != null ? returned(f) : new Ty.Fn(d, m.env());
            case "pair":
                return of(d.get("value"));
            case "shorthand_property_identifier":
                return name(d, d.text);
            case "enum_assignment", "property_identifier":
                return new Ty.Inst(m.owner(), List.of());
            case "public_field_definition",
            "property_signature",
            "required_parameter",
            "optional_parameter":
                return d.get("type") != null ? type(d.get("type"), m.env()) : of(d.get("value"));
            default:
                return null;
        }
    }

    /** What iterating or indexing a value gives. */
    @Nullable Ty element(@Nullable Ty t, @Nullable Node index) {
        if (t instanceof Ty.Union u) {
            Ty out = null;
            for (Ty x : u.of()) {
                out = union(out, element(x, index));
            }
            return out;
        }
        if (t instanceof Ty.Tuple p) {
            if (index != null && index.is("number") && index.text.matches("\\d")) {
                int at = Integer.parseInt(index.text);
                return at < p.of().size() ? p.of().get(at) : null;
            }
            Ty out = null;
            for (Ty x : p.of()) {
                out = union(out, x);
            }
            return out;
        }
        if (t instanceof Ty.Ext e) {
            return switch (e.name()) {
                case "Array", "Set" -> e.arg(0);
                case "Record" -> e.arg(1);
                case "Map" -> index == null ? tuple(e.arg(0), e.arg(1)) : null;
                default -> null;
            };
        }
        if (t instanceof Ty.Obj o) {
            Node sig = o.node().of("index_signature");
            return sig == null ? null : type(sig.get("type"), o.env());
        }
        return null;
    }

    static Ty tuple(@Nullable Ty a, @Nullable Ty b) {
        List<Ty> of = new ArrayList<>();
        of.add(a);
        of.add(b);
        return new Ty.Tuple(of);
    }

    /** The inside of a wrapper of this name, or the type itself when it is not wrapped. */
    static @Nullable Ty unwrap(@Nullable Ty t, String wrapper) {
        return t instanceof Ty.Ext e && e.name().equals(wrapper) ? e.arg(0) : t;
    }

    /** The class a class value makes, for {@code inject(X)} and its like. */
    static @Nullable Ty instance(@Nullable Ty t) {
        if (t instanceof Ty.Stat s) {
            return new Ty.Inst(s.decl(), List.of());
        }
        return t instanceof Ty.Ext e
                ? "InjectionToken".equals(e.name())
                        ? e.arg(0)
                        : e.name().startsWith("library:")
                                ? Library.named(e.name().substring(8), List.of())
                                : null
                : null;
    }
}
