package com.dragonsoftworks.javablaze.index.web.ts;

import com.dragonsoftworks.javablaze.index.web.ts.Project.Symbol;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * What an expression is, read from declarations: annotations, initializers, returns, and the few
 * library functions that {@link Declarations} and {@link Library} know. What it cannot read is
 * null, never a guess.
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
    private boolean apart;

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

    /**
     * Reads an expression by itself, asking nothing of the place it stands in: that place is being
     * read. What comes out holds here only and is not kept.
     */
    @Nullable Ty apart(Node n) {
        if (memo == null && n.typed) {
            return n.type;
        }
        Map<Node, Ty> outer = memo;
        boolean before = apart;
        memo = new HashMap<>();
        apart = true;
        try {
            return of(n);
        } finally {
            memo = outer;
            apart = before;
        }
    }

    /** Whether an expression is read by itself. */
    boolean apart() {
        return apart;
    }

    /** The type parameters of a class seen from a node that stand for something, by name. */
    Map<String, Ty> boundAt(Node at) {
        if (bound.isEmpty()) {
            return NO_ENV;
        }
        Map<String, Ty> out = new HashMap<>();
        bound.forEach((p, t) -> {
            String name = p.textAt("name");
            if (Scopes.local(at, name) == p) {
                out.put(name, t);
            }
        });
        return out;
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
            case "nested_identifier" -> property(e.get("object"), e.get("property").text);
            case "type_assertion" -> type(e.first().first(), NO_ENV);
            case "subscript_expression" -> {
                Ty o = of(e.get("object"));
                String key = e.stringAt("index");
                yield key != null ? member(o, key) : element(o, e.get("index"));
            }
            case "call_expression" -> call(e);
            case "new_expression" -> created(e);
            case "instantiation_expression" -> instantiation(e);
            case "await_expression" -> unwrap(of(e.first()), "Promise");
            case "parenthesized_expression", "non_null_expression" -> of(e.first());
            case "sequence_expression" -> of(e.parts().get(e.parts().size() - 1));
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
                    "generator_function",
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

    /** What {@code this} is: the instance, or the class itself in a static member. */
    private static @Nullable Ty self(Node e) {
        Node c = Scopes.self(e);
        if (c == null) {
            return null;
        }
        Node member = e;
        while (member.parent != null && !member.parent.is("class_body")) {
            member = member.parent;
        }
        return member.of("static") != null || member.is("class_static_block")
                ? new Ty.Stat(c)
                : new Ty.Inst(c, List.of());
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
        boolean unlike = false;
        boolean spread = false;
        for (Node n : e.parts()) {
            spread |= n.is("spread_element");
            Ty t = n.is("spread_element") ? element(of(n.first()), null) : of(n);
            unlike |= !all.isEmpty() && !Objects.equals(all.get(0), t);
            all.add(t);
            one = union(one, t);
        }
        return unlike && !spread ? new Ty.Tuple(all) : new Ty.Ext("Array", listOf(one));
    }

    /** A tuple as the array of what its items are. */
    static @Nullable Ty widened(@Nullable Ty t) {
        if (!(t instanceof Ty.Tuple p)) {
            return t;
        }
        Ty one = null;
        for (Ty x : p.of()) {
            one = union(one, x);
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
                        ? project.libraryMember(project.top(object.source, object.text), name)
                        : null;
        return named != null ? value(named) : member(of(object), name);
    }

    /** The declaration nodes a value name reaches, local first. */
    @Nullable Ty name(Node at, String name) {
        Node local = Scopes.local(at, name);
        if (local != null) {
            Ty known = declared(local, NO_ENV);
            Node narrowed = Narrowing.narrowed(at, name);
            return narrowed == null ? known : memberTable.narrowed(known, narrowed);
        }
        Source s = at.source;
        if (s.component != null) {
            Ty ref = s.refs.get(name);
            return ref != null ? ref : templateName(at, name);
        }
        return value(project.top(s, name));
    }

    /** A name in a template: a pipe, an event, else a member of the component. */
    private @Nullable Ty templateName(Node at, String name) {
        Source s = at.source;
        if (name.startsWith(PipeCalls.PIPE)) {
            Node pipe = s.pipes.get(name);
            Ty made =
                    pipe == null
                            ? instance(value(Declarations.pipe(name)))
                            : new Ty.Inst(pipe, List.of());
            return member(made, "transform");
        }
        if (s.contexts.containsKey(name)) {
            return context(at, s.contexts.get(name));
        }
        List<Source.Event> events = s.events.get(name);
        return events == null
                ? member(new Ty.Inst(s.component, List.of()), name)
                : event(at, events);
    }

    /**
     * What the first directive that has a context guard says its context is, else what the outlets
     * of the template give it. An outlet inside the template itself passes on what it was given.
     */
    private @Nullable Ty context(Node at, Source.Context context) {
        Map<String, Node> inputs = contextInputs(at, context);
        for (Node d : context.on()) {
            Ty.Inst directive = new Ty.Inst(d, generics.bound(d, inputs, 0));
            for (Member guard : members(directive, "ngTemplateContextGuard")) {
                Ty said = guarded(guard, directive);
                if (said != null) {
                    return said;
                }
            }
        }
        Node own = Scopes.around(at, "statement_block");
        Ty out = null;
        for (String name : context.given()) {
            Node given = at.source.given(name);
            if (given != null && (own == null || given.start < own.start || given.end > own.end)) {
                out = union(out, of(given));
            }
        }
        return out;
    }

    private static Map<String, Node> contextInputs(Node at, Source.Context context) {
        Map<String, Node> inputs = new LinkedHashMap<>();
        context.inputs()
                .forEach((name, given) -> {
                    Node value = at.source.given(given);
                    if (value != null) {
                        inputs.put(name, value);
                    }
                });
        return inputs;
    }

    /** What a context guard says for a directive instance, or null when it says nothing. */
    private @Nullable Ty guarded(Member guard, Ty.Inst directive) {
        Node fn = guard.decls().get(0);
        Node says = fn.firstAt("return_type");
        if (says == null || !says.is("type_predicate")) {
            return null;
        }
        Ty.Fn called = generics.given(new Ty.Fn(fn, guard.env()), List.of(directive));
        return type(says.get("type"), called.env());
    }

    /** What an event hands over; the inputs beside it say what the class is generic in. */
    private @Nullable Ty event(Node at, List<Source.Event> events) {
        for (Source.Event e : events) {
            String output = Bindings.member(this, e.on(), e.name(), 0);
            if (output != null) {
                Map<String, Node> inputs = new LinkedHashMap<>();
                e.inputs().forEach((name, given) -> inputs.put(name, at.source.given(given)));
                List<Ty> args = generics.bound(e.on(), inputs, 0);
                return places.emitted(member(new Ty.Inst(e.on(), args), output));
            }
        }
        return null;
    }

    @Nullable Ty value(@Nullable Symbol s) {
        if (s == null) {
            return null;
        }
        if ("*".equals(s.name())) {
            return s.library() ? null : new Ty.Module(s.file());
        }
        for (Node d : project.known(s)) {
            if (!d.is("interface_declaration", "type_alias_declaration")) {
                return declared(d, NO_ENV);
            }
        }
        return s.library() ? ext("library:" + s.name()) : null;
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
            return new Ty.Inst(
                    s.decl(), args.isEmpty() ? generics.made(s.decl(), arguments(e)) : args);
        }
        if (t != null && callable(t, "construct_signature") instanceof Ty.Fn made) {
            return returned(instantiated(made, e, arguments(e), null));
        }
        if (c == null) {
            return null;
        }
        String name =
                c.is("identifier")
                        ? c.text
                        : c.is("member_expression") ? c.get("property").text : "";
        return name.isEmpty() ? null : Library.named(name, args);
    }

    /** A value expression with type arguments, as the class with those arguments. */
    private @Nullable Ty instantiation(Node e) {
        Ty base = of(e.first());
        List<Ty> args = typeArguments(e);
        if (base instanceof Ty.Stat s) {
            return new Ty.Inst(s.decl(), args);
        }
        if (base instanceof Ty.Ext x && x.name().startsWith("library:") && !args.isEmpty()) {
            Ty named = Library.named(x.name().substring(8), args);
            return named != null ? named : base;
        }
        return base;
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
            Node object = fn.get("object");
            Ty o = of(object);
            String name = fn.get("property").text;
            Ty known = Library.call(this, o, name, e, args);
            if (known != null) {
                return known;
            }
            if (object.is("identifier")) {
                Ty global = Library.namespace(this, object.text, name, e, args);
                if (global != null) {
                    return global;
                }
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
        return callable(f, "call_signature") instanceof Ty.Fn g
                ? returned(instantiated(g, call, args, null))
                : null;
    }

    /** A function, or the signature a value is called or constructed by; null for another type. */
    Ty.@Nullable Fn callable(@Nullable Ty t, String signature) {
        if (t instanceof Ty.Fn f) {
            return f;
        }
        if (t instanceof Ty.Inst i) {
            return signature(
                    i.decl().get("body"), signature, WrittenTypes.environment(i.decl(), i.args()));
        }
        return t instanceof Ty.Obj o ? signature(o.node(), signature, o.env()) : null;
    }

    private static Ty.@Nullable Fn signature(
            @Nullable Node body, String kind, Map<String, Ty> env) {
        if (body == null || body.of(kind) == null) {
            return null;
        }
        return new Ty.Fn(body.of(kind), env);
    }

    /** The return type a function or a signature writes, or null. */
    static @Nullable Node returnType(Node f) {
        return f.is("construct_signature", "constructor_type")
                ? f.get("type")
                : f.get("return_type");
    }

    /** What a function gives back: its annotation, else its body. */
    @Nullable Ty returned(Ty.Fn f) {
        Node n = f.node();
        Node gives = returnType(n);
        if (gives != null) {
            return type(gives, f.env());
        }
        Node body = n.get("body");
        if (body == null || n.busy) {
            return null;
        }
        return inClass(n, f.env(), () -> inferred(n, body, f.env().get(THIS)));
    }

    /** Reads a part of a class while its type parameters stand for what an environment says. */
    @Nullable Ty inClass(Node part, Map<String, Ty> env, Supplier<@Nullable Ty> reader) {
        Map<Node, Ty> own = classArguments(part, env);
        if (bound.entrySet().containsAll(own.entrySet())) {
            return reader.get();
        }
        Map<Node, Ty> outer = bound;
        Map<Node, Ty> outerMemo = memo;
        bound = new HashMap<>(outer);
        bound.putAll(own);
        memo = new HashMap<>();
        try {
            return reader.get();
        } finally {
            bound = outer;
            memo = outerMemo;
        }
    }

    /** The type arguments a member's environment holds for the parameters of its class. */
    private static Map<Node, Ty> classArguments(Node part, Map<String, Ty> env) {
        Node c = env.isEmpty() ? null : Scopes.self(part);
        if (c == null || c.get("type_parameters") == null) {
            return Map.of();
        }
        Map<Node, Ty> out = new HashMap<>();
        for (Node p : c.get("type_parameters").parts()) {
            Ty given = env.get(p.get("name").text);
            if (given != null) {
                out.put(p, given);
            }
        }
        return out;
    }

    /** Stands in the environment of a member for the value it is read off. */
    static final String THIS = "this";

    private @Nullable Ty inferred(Node n, Node body, @Nullable Ty receiver) {
        if (n.of("*") != null) {
            return yielded(body);
        }
        boolean async = n.of("async") != null;
        Ty out = null;
        if (body.is("statement_block")) {
            List<Node> found = new ArrayList<>();
            returns(body, found);
            for (Node r : found) {
                out = union(out, receiver != null && r.is("this") ? receiver : of(r));
            }
        } else {
            out = of(body);
        }
        return async ? ext("Promise", unwrap(out, "Promise")) : out;
    }

    /** What a generator without an annotation hands out. */
    private Ty yielded(Node body) {
        List<Node> found = new ArrayList<>();
        given(body, "yield_expression", found);
        Ty out = null;
        for (Node y : found) {
            Ty one = y.first() == null ? null : of(y.first());
            out = union(out, y.of("*") == null ? one : element(one, null));
        }
        return ext("Generator", out);
    }

    static void returns(Node n, List<Node> out) {
        List<Node> found = new ArrayList<>();
        given(n, "return_statement", found);
        found.stream().map(Node::first).filter(Objects::nonNull).forEach(out::add);
    }

    /** The statements of a kind that belong to a function itself, not to one inside it. */
    private static void given(Node n, String kind, List<Node> out) {
        for (Node c : n.children) {
            if (c.is(kind)) {
                out.add(c);
            } else if (!c.is(Scopes.FUNCTIONS) && !c.is(Scopes.CLASSES)) {
                given(c, kind, out);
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

    /** The type whose keys an object type is mapped over, or null. */
    @Nullable Ty mappedOver(Node objectType, Map<String, Ty> env) {
        return written.mappedOver(objectType, env);
    }

    /** What a mapped type holds at a key. */
    @Nullable Ty mappedAt(Node objectType, Map<String, Ty> env, String key) {
        return written.mappedAt(objectType, env, key);
    }

    /** The class, interface or alias a type name stands for where it is written, or null. */
    @Nullable Node declaration(Node name) {
        return written.declaration(name);
    }

    /** The declarations a value name reaches: a local one, else each top-level one. */
    List<Node> valueDeclarations(Node identifier) {
        return memberTable.valueDeclarations(identifier);
    }

    /** A type a library declares, by the module and name it is imported from. */
    @Nullable Ty library(String module, String name, List<Ty> args) {
        return written.library(module, name, args);
    }

    /** A value as the class or interface it is or extends, with its arguments, or null. */
    Ty.@Nullable Inst as(@Nullable Ty t, Node declaration) {
        return memberTable.as(t, declaration, 0);
    }

    /** What a function takes at a place, as its parameter writes it, or null. */
    @Nullable Ty parameter(Ty.Fn f, int at) {
        return places.writtenParameter(f, at);
    }

    List<Ty> typeArguments(Node call) {
        return written.typeArguments(call);
    }

    /** The members of the project a name reaches on a type; several for a union. */
    List<Member> members(@Nullable Ty t, String name) {
        List<Member> out = memberTable.members(t, name);
        out.removeIf(m -> Declarations.holds(m.owner().source.path));
        return out;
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
        if (t instanceof Ty.Inst i) {
            return i;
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
