package com.dragonsoftworks.javablaze.index.web.ts;

import com.dragonsoftworks.javablaze.index.web.ts.Project.Symbol;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * What an expression is, read from declarations: annotations, initializers, returns, and the few
 * library calls {@link Library} names. What it cannot read is null, never a guess.
 */
final class Types {

    static final Map<String, Ty> NO_ENV = Map.of();

    /** How far a walk through declarations of types goes. */
    static final int DEPTH = 12;

    /** A class or interface something extends, with its type arguments. */
    record Base(Node decl, List<Ty> args) {}

    /** A member as declared: the class, interface or object that holds it, and what binds there. */
    record Member(Node owner, List<Node> decls, Map<String, Ty> env) {}

    private final Project project;
    private final Places places;
    private final Generics generics;
    private final WrittenTypes written;
    private final Members memberTable;
    private Map<Node, Ty> bound = Map.of();
    private @Nullable Map<Node, Ty> memo;

    Types(Project project) {
        this.project = Objects.requireNonNull(project);
        this.places = new Places(this);
        this.generics = new Generics(this);
        this.written = new WrittenTypes(this, project);
        this.memberTable = new Members(this, project);
    }

    // ---- expressions

    @Nullable Ty of(@Nullable Node e) {
        return e == null ? null : once(e, this::read);
    }

    /**
     * Reads a node's type once; a node that is being read gives null. While type arguments are
     * bound, what is read holds for them only and is kept apart from the node.
     */
    @Nullable Ty once(Node n, Function<Node, @Nullable Ty> reader) {
        if (memo == null && n.typed) {
            return n.type;
        }
        if (memo != null && memo.containsKey(n)) {
            return memo.get(n);
        }
        if (n.busy) {
            return null;
        }
        n.busy = true;
        try {
            Ty t = reader.apply(n);
            if (memo == null) {
                n.type = t;
                n.typed = true;
            } else {
                memo.put(n, t);
            }
            return t;
        } finally {
            n.busy = false;
        }
    }

    /** What a type parameter of a class stands for in the method being read, or null. */
    @Nullable Ty boundTo(Node typeParameter) {
        return bound.get(typeParameter);
    }

    private @Nullable Ty read(Node e) {
        return switch (e.kind) {
            case "identifier", "shorthand_property_identifier" -> name(e, e.text);
            case "this" -> self(e);
            case "super" -> {
                Node c = Scopes.self(e);
                List<Base> all = c == null ? List.of() : bases(c, NO_ENV, false);
                yield all.isEmpty() ? null : new Ty.Inst(all.get(0).decl(), all.get(0).args());
            }
            case "member_expression" -> {
                Node p = e.get("property");
                yield p == null ? null : property(e.get("object"), p.text);
            }
            case "subscript_expression" -> {
                Ty o = of(e.get("object"));
                String key = e.stringAt("index");
                yield key != null ? member(o, key) : element(o, e.get("index"));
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
        String o = e.kindAt("operator");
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

    static List<Ty> listOf(@Nullable Ty t) {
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

    private @Nullable Ty property(Node object, String name) {
        Symbol named =
                object.is("identifier") && Scopes.local(object, object.text) == null
                        ? project.reactMember(project.top(object.source, object.text), name)
                        : null;
        return named != null ? value(named) : member(of(object), name);
    }

    /** The declaration nodes a value name reaches, local first. */
    @Nullable Ty name(Node at, String name) {
        Node local = Scopes.local(at, name);
        if (local != null) {
            Ty known = declared(local, NO_ENV);
            Node narrowed =
                    known == null || known instanceof Ty.Union
                            ? Narrowing.narrowed(at, name)
                            : null;
            return narrowed == null ? known : instance(of(narrowed));
        }
        Source s = at.source;
        if (s.component != null) {
            Ty ref = s.refs.get(name);
            return ref != null ? ref : member(new Ty.Inst(s.component, List.of()), name);
        }
        return value(project.top(s, name));
    }

    @Nullable Ty value(@Nullable Symbol s) {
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
                return places.stage(x, args, args.size());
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
            return returned(instantiated(g, call, args, null));
        }
        return null;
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
        Map<Node, Ty> own = classArguments(f);
        if (bound.entrySet().containsAll(own.entrySet())) {
            return inferred(n, body);
        }
        Map<Node, Ty> outer = bound;
        Map<Node, Ty> outerMemo = memo;
        bound = new HashMap<>(outer);
        bound.putAll(own);
        memo = new HashMap<>();
        try {
            return inferred(n, body);
        } finally {
            bound = outer;
            memo = outerMemo;
        }
    }

    /** The type arguments a method's environment holds for the parameters of its class. */
    private static Map<Node, Ty> classArguments(Ty.Fn f) {
        Node c = Scopes.self(f.node());
        if (c == null || c.get("type_parameters") == null) {
            return Map.of();
        }
        Map<Node, Ty> out = new HashMap<>();
        for (Node p : c.get("type_parameters").parts()) {
            Ty given = f.env().get(p.get("name").text);
            if (given != null) {
                out.put(p, given);
            }
        }
        return out;
    }

    private @Nullable Ty inferred(Node n, Node body) {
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

    // ---- where things stand, written types, members

    /** The type of a pattern or of a name inside one. */
    @Nullable Ty pattern(Node p) {
        return places.pattern(p);
    }

    /** The props a JSX attribute name belongs to, or null. */
    @Nullable Ty props(Node attributeName) {
        return places.props(attributeName);
    }

    /** The type the place of an expression asks for, or null. */
    @Nullable Ty expected(Node e) {
        return places.expected(e);
    }

    /** A called function at its fitting overload, with its type parameters bound. */
    Ty.Fn instantiated(Ty.Fn f, Node call, List<Node> args, @Nullable Node skip) {
        return generics.instantiate(f, call, args, skip);
    }

    @Nullable Ty type(@Nullable Node t, Map<String, Ty> env) {
        return written.type(t, env);
    }

    List<Ty> typeArguments(Node call) {
        return written.typeArguments(call);
    }

    /** The members a name reaches on a type; several for a union. */
    List<Member> members(@Nullable Ty t, String name) {
        return memberTable.members(t, name);
    }

    @Nullable Ty member(@Nullable Ty t, String name) {
        return memberTable.member(t, name);
    }

    /** What a class extends (and implements), or an interface extends. */
    List<Base> bases(Node c, Map<String, Ty> env, boolean implemented) {
        return memberTable.bases(c, env, implemented);
    }

    /** What iterating or indexing a value gives. */
    @Nullable Ty element(@Nullable Ty t, @Nullable Node index) {
        return memberTable.element(t, index);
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
        if (t instanceof Ty.Group g) {
            return g;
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
