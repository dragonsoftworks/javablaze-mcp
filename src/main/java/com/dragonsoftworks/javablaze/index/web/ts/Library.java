package com.dragonsoftworks.javablaze.index.web.ts;

import com.dragonsoftworks.javablaze.rules.web.SignalStore;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The library calls no declaration in {@link Declarations} can spell out: Angular's {@code inject}
 * and signal queries, its injectors, and the features of a signal store.
 */
final class Library {

    /** Relatives that answer the same questions, by the name the others are read as. */
    private static final Map<String, String> FAMILIES =
            Map.ofEntries(
                    Map.entry("WritableSignal", "Signal"),
                    Map.entry("InputSignal", "Signal"),
                    Map.entry("InputSignalWithTransform", "Signal"),
                    Map.entry("ModelSignal", "Signal"),
                    Map.entry("ReadonlyArray", "Array"),
                    Map.entry("ReadonlyMap", "Map"),
                    Map.entry("WeakMap", "Map"),
                    Map.entry("ReadonlySet", "Set"),
                    Map.entry("PromiseLike", "Promise"));

    /** Types that stand for what they wrap when a member is read. */
    private static final Set<String> TRANSPARENT =
            Set.of(
                    "Partial",
                    "Required",
                    "Readonly",
                    "NonNullable",
                    "Omit",
                    "Pick",
                    "Exclude",
                    "Extract",
                    "DeepReadonly",
                    "Mutable",
                    "NoInfer",
                    "SpyObj",
                    "Spy",
                    "Mocked",
                    "MockedObject",
                    "MockedClass",
                    "MockedFunction",
                    "DeepMocked");

    private static final Set<String> INJECTORS =
            Set.of("Injector", "EnvironmentInjector", "library:TestBed", "TestBed");

    private Library() {}

    static String family(String name) {
        return FAMILIES.getOrDefault(name, name);
    }

    /** Whether a type stands for what it wraps. */
    static boolean transparent(String name) {
        return TRANSPARENT.contains(name);
    }

    /** A library type as written, with its arguments. */
    static @Nullable Ty named(String name, List<Ty> args) {
        if (TRANSPARENT.contains(name)) {
            return args.isEmpty() ? null : args.get(0);
        }
        return new Ty.Ext(family(name), args);
    }

    static Ty signal(@Nullable Ty t) {
        return Types.ext("Signal", t);
    }

    private static Ty callback(@Nullable Ty... params) {
        List<Ty> out = new ArrayList<>();
        for (Ty p : params) {
            out.add(p);
        }
        return new Ty.Callback(out);
    }

    /** The value of an option of a call's object argument, or null. */
    private static @Nullable Node option(List<Node> args, String name) {
        for (Node a : args) {
            if (a.is("object")) {
                List<Node> m = Scopes.members(a, name);
                if (!m.isEmpty()) {
                    return m.get(0).is("pair") ? m.get(0).get("value") : m.get(0);
                }
            }
        }
        return null;
    }

    // ---- functions a file imports from a library

    static @Nullable Ty library(Types types, String name, Node call, List<Node> args) {
        List<Ty> given = types.typeArguments(call);
        Ty typed = given.isEmpty() ? null : given.get(0);
        Ty first = args.isEmpty() ? null : types.of(args.get(0));
        return switch (name) {
            case "inject", "viewChild", "contentChild", "viewChildren", "contentChildren" ->
                    injected(types, name, args, typed, first);
            case "createActionGroup" -> NgRx.actionGroup(call, args);
            case "createFeature" -> NgRx.feature(types, args);
            case SignalStore.STORE -> store(types, call);
            default -> null;
        };
    }

    /**
     * A call on a test library's global namespace: {@code jasmine.createSpyObj}, {@code vi.mocked}.
     */
    static @Nullable Ty namespace(
            Types types, String object, String name, Node call, List<Node> args) {
        if ("createSpyObj".equals(name) && "jasmine".equals(object)) {
            List<Ty> given = types.typeArguments(call);
            return given.isEmpty() ? null : given.get(0);
        }
        if ("mocked".equals(name)
                && ("vi".equals(object) || "vitest".equals(object) || "jest".equals(object))
                && !args.isEmpty()) {
            return types.of(args.get(0));
        }
        return null;
    }

    /** The members a signal store gathers from the feature calls it is built with. */
    private static @Nullable Ty store(Types types, Node call) {
        return features(types, call, TyValues.arguments(call));
    }

    private static Ty.@Nullable Group features(Types types, Node call, List<Node> args) {
        Ty.Group out = new Ty.Group(ownerOf(call), new ArrayList<>(), new HashSet<>());
        addFeatures(types, args, out, 0);
        return out.decls().isEmpty() ? null : out;
    }

    private static Node ownerOf(Node call) {
        return call.parent != null && call.parent.is("variable_declarator") ? call.parent : call;
    }

    private static void addFeatures(Types types, List<Node> args, Ty.Group out, int depth) {
        if (depth > Types.DEPTH) {
            return;
        }
        for (Node arg : args) {
            addFeature(types, unwrap(arg), out, depth);
        }
    }

    /** One feature argument: a feature call, an inline composition, or a name holding one. */
    private static void addFeature(Types types, @Nullable Node arg, Ty.Group out, int depth) {
        if (arg == null || depth > Types.DEPTH) {
            return;
        }
        if (arg.is(Scopes.FUNCTIONS)) {
            if (types.of(arg) instanceof Ty.Fn f) {
                addFunctionFeature(types, f, out, depth);
            }
            return;
        }
        if (arg.is("identifier")) {
            for (Node d : types.valueDeclarations(arg)) {
                if (d.is(Scopes.FUNCTIONS)) {
                    if (types.of(d) instanceof Ty.Fn f) {
                        addFunctionFeature(types, f, out, depth);
                    }
                } else if (d.is("identifier")
                        && d.parent != null
                        && d.parent.is("variable_declarator")) {
                    addFeature(types, unwrap(d.parent.get("value")), out, depth + 1);
                }
            }
            return;
        }
        if (!arg.is("call_expression")) {
            return;
        }
        Node fn = arg.get("function");
        if (fn == null || !fn.is("identifier")) {
            return;
        }
        String name = fn.text;
        if (SignalStore.STATE.contains(name)) {
            addStateFeature(types, arg, name, out);
        } else if (SignalStore.ENTITIES.equals(name)) {
            List<Node> members = EntityMembers.of(types, arg);
            out.decls().addAll(members);
            out.state().addAll(members);
        } else if (SignalStore.COMPUTED.contains(name) || SignalStore.METHODS.contains(name)) {
            TyValues.arguments(arg).forEach(a -> addReturned(a, out.decls()));
        } else if (SignalStore.FEATURE.equals(name)) {
            addFeatures(types, TyValues.arguments(arg), out, depth + 1);
        } else {
            addProjectFeature(types, fn, out, depth);
        }
    }

    private static void addStateFeature(Types types, Node call, String name, Ty.Group out) {
        int before = out.decls().size();
        addState(types, call, out.decls());
        if (SignalStore.SIGNALS.contains(name)) {
            out.state().addAll(out.decls().subList(before, out.decls().size()));
        }
    }

    /** The members a project function's returned {@code signalStoreFeature} calls give. */
    private static void addProjectFeature(Types types, Node fn, Ty.Group out, int depth) {
        if (types.of(fn) instanceof Ty.Fn f) {
            addFunctionFeature(types, f, out, depth);
        }
    }

    /** The members the returned {@code signalStoreFeature} calls of one function give. */
    private static void addFunctionFeature(Types types, Ty.Fn f, Ty.Group out, int depth) {
        Node body = f.node().get("body");
        if (body == null) {
            return;
        }
        List<Node> returns = new ArrayList<>();
        if (body.is("statement_block")) {
            TyValues.returns(body, returns);
        } else {
            returns.add(body);
        }
        for (Node r : returns) {
            Node expr = unwrap(r);
            if (expr == null || !expr.is("call_expression")) {
                continue;
            }
            Node call = expr.get("function");
            if (call != null && call.is("identifier") && SignalStore.FEATURE.equals(call.text)) {
                addFeatures(types, TyValues.arguments(expr), out, depth + 1);
            }
        }
    }

    /**
     * The members a state feature holds: from the type it writes, else from an object, a constant
     * or a function returning one.
     */
    private static void addState(Types types, Node call, List<Node> out) {
        int before = out.size();
        types.typeArguments(call).forEach(t -> addState(types, t, out, 0));
        if (out.size() == before) {
            TyValues.arguments(call).forEach(a -> addState(types, types.of(a), out, 0));
        }
    }

    private static void addState(Types types, @Nullable Ty t, List<Node> out, int depth) {
        if (t == null || depth > Types.DEPTH) {
            return;
        }
        switch (t) {
            case Ty.Union u -> u.of().forEach(x -> addState(types, x, out, depth + 1));
            case Ty.Group g -> out.addAll(g.decls());
            case Ty.Inst i -> addInstanceState(types, i, out, depth);
            case Ty.Obj o -> {
                if (o.node().is("object", "object_type")) {
                    out.addAll(Scopes.members(o.node()));
                }
            }
            case Ty.Fn f -> addState(types, types.returned(f), out, depth + 1);
            default -> {}
        }
    }

    private static void addInstanceState(Types types, Ty.Inst i, List<Node> out, int depth) {
        out.addAll(Scopes.members(i.decl()));
        Map<String, Ty> env = WrittenTypes.environment(i.decl(), i.args());
        for (Types.Base b : types.bases(i.decl(), env, false)) {
            addState(types, new Ty.Inst(b.decl(), b.args()), out, depth + 1);
        }
    }

    private static void addObject(Node n, List<Node> out) {
        Node object = unwrap(n);
        if (object != null && object.is("object")) {
            out.addAll(Scopes.members(object));
        }
    }

    static void addReturned(Node fn, List<Node> out) {
        Node function = unwrap(fn);
        if (function == null
                || !function.is("arrow_function", "function_expression", "function_declaration")) {
            return;
        }
        Node body = function.get("body");
        if (body == null) {
            return;
        }
        if (!body.is("statement_block")) {
            addObject(body, out);
            return;
        }
        List<Node> returns = new ArrayList<>();
        TyValues.returns(body, returns);
        returns.forEach(r -> addObject(r, out));
    }

    private static @Nullable Node unwrap(@Nullable Node n) {
        while (n != null
                && n.is(
                        "parenthesized_expression",
                        "as_expression",
                        "satisfies_expression",
                        "non_null_expression")) {
            n = n.first();
        }
        return n;
    }

    /** What {@code inject} and the queries give: the instance, in a signal for a query. */
    private static @Nullable Ty injected(
            Types types, String name, List<Node> args, @Nullable Ty typed, @Nullable Ty first) {
        Node read = option(args, "read");
        Ty one = typed;
        if (one == null) {
            one = TyValues.instance(read == null ? first : types.of(read));
        }
        if ("inject".equals(name)) {
            return one;
        }
        return signal(name.endsWith("ren") ? Types.ext("Array", one) : one);
    }

    /** What a library function hands to the callback at a place. */
    static @Nullable Ty libraryArgument(
            Types types, String name, Node call, List<Node> args, int at) {
        if (at == 0
                && (SignalStore.COMPUTED.contains(name) || SignalStore.METHODS.contains(name))) {
            return membersBefore(types, call);
        }
        if (at == 0 && "createFeature".equals(name)) {
            return NgRx.config(types, args);
        }
        if (at == 0 && SignalStore.HOOKS.contains(name)) {
            // each function of an object of hooks takes the store
            Ty store = membersBefore(types, call);
            return args.get(0).is("object") ? Types.ext("Record", null, store) : store;
        }
        return null;
    }

    /** The state a store holds, as plain values rather than signals. */
    static @Nullable Ty state(@Nullable Ty store) {
        return store instanceof Ty.Group g
                ? new Ty.Group(g.owner(), List.copyOf(g.state()), Set.of())
                : null;
    }

    /** The store members gathered by the feature calls before this call. */
    private static @Nullable Ty membersBefore(Types types, Node call) {
        Node arguments = call.parent;
        if (arguments == null
                || arguments.parent == null
                || !arguments.parent.is("call_expression")) {
            return null;
        }
        Node owner = arguments.parent;
        Node fn = owner.get("function");
        if (fn == null
                || !fn.is("identifier")
                || !SignalStore.STORE.equals(fn.text) && !SignalStore.FEATURE.equals(fn.text)) {
            return null;
        }
        List<Node> args = TyValues.arguments(owner);
        Ty before = features(types, owner, args.subList(0, args.indexOf(call)));
        return before == null ? null : callback(before);
    }

    // ---- members and methods of library values

    /** What a member no declaration describes gives. */
    static @Nullable Ty member(Ty.Ext e, String name) {
        return switch (e.name()) {
            case "Record" -> e.arg(1);
            case "library:viewChild", "library:contentChild" -> "required".equals(name) ? e : null;
            default -> null;
        };
    }

    /** What a method of an injector gives; null for any other value. */
    static @Nullable Ty call(Types types, @Nullable Ty on, String name, List<Node> args) {
        return on instanceof Ty.Ext e && INJECTORS.contains(e.name())
                ? injectorCall(types, e, name, args)
                : null;
    }

    private static @Nullable Ty injectorCall(Types types, Ty.Ext e, String name, List<Node> args) {
        return switch (name) {
            case "get", "inject" -> made(types, args);
            case "createComponent" ->
                    args.isEmpty() ? null : Types.ext("ComponentFixture", made(types, args));
            case "runInInjectionContext" -> types.returnedBy(args, 0);
            default -> e;
        };
    }

    /** The instance of the class the first argument names. */
    private static @Nullable Ty made(Types types, List<Node> args) {
        return args.isEmpty() ? null : TyValues.instance(types.of(args.get(0)));
    }
}
