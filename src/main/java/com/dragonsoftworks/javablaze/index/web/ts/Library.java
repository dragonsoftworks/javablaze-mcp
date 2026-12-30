package com.dragonsoftworks.javablaze.index.web.ts;

import com.dragonsoftworks.javablaze.rules.web.SignalStore;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The library calls no declaration in {@link Declarations} can spell out: Angular's {@code inject},
 * signals and queries, the features of a signal store, and the methods of arrays, maps and
 * promises.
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

    private static final Set<String> SAME_LIST =
            Set.of(
                    "filter",
                    "slice",
                    "concat",
                    "sort",
                    "reverse",
                    "toSorted",
                    "toReversed",
                    "toSpliced",
                    "splice",
                    "with",
                    "fill");
    private static final Set<String> ONE_OF_LIST = Set.of("find", "findLast", "at", "pop", "shift");
    private static final Set<String> LIST_CALLBACKS =
            Set.of(
                    "map",
                    "filter",
                    "find",
                    "findLast",
                    "findIndex",
                    "findLastIndex",
                    "some",
                    "every",
                    "forEach",
                    "flatMap");
    private static final Set<String> ITEM_TAKERS = Set.of("push", "unshift", "includes", "indexOf");
    private static final Set<String> SORTS = Set.of("sort", "toSorted");
    private static final Set<String> SAME_SIGNAL = Set.of("asReadonly");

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
            case "signal", "input", "model" -> signal(typed != null ? typed : first);
            case "computed" -> signal(typed != null ? typed : types.returnedBy(args, 0));
            case "untracked", "runInInjectionContext" -> ran(types, args, first);
            case "getState" -> args.isEmpty() ? null : state(types.of(args.get(0)));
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
        return features(types, call, Types.arguments(call));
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
            Types.arguments(arg).forEach(a -> addReturned(a, out.decls()));
        } else if (SignalStore.FEATURE.equals(name)) {
            addFeatures(types, Types.arguments(arg), out, depth + 1);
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
            Types.returns(body, returns);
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
                addFeatures(types, Types.arguments(expr), out, depth + 1);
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
            Types.arguments(call).forEach(a -> addState(types, types.of(a), out, 0));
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
        Types.returns(body, returns);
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
            one = Types.instance(read == null ? first : types.of(read));
        }
        if ("inject".equals(name)) {
            return one;
        }
        return signal(name.endsWith("ren") ? Types.ext("Array", one) : one);
    }

    /** What a function that runs its last argument gives. */
    private static @Nullable Ty ran(Types types, List<Node> args, @Nullable Ty first) {
        Ty given = types.returnedBy(args, args.size() - 1);
        return given != null ? given : Types.unwrap(first, "Signal");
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
        List<Ty> given = types.typeArguments(call);
        return switch (name) {
            case "signal", "input", "model" -> at == 0 && !given.isEmpty() ? given.get(0) : null;
            case SignalStore.PATCH -> at > 0 ? stateOf(types.of(args.get(0))) : null;
            default -> null;
        };
    }

    /** The state a store holds, as plain values rather than signals. */
    private static @Nullable Ty state(@Nullable Ty store) {
        return store instanceof Ty.Group g
                ? new Ty.Group(g.owner(), List.copyOf(g.state()), Set.of())
                : null;
    }

    /** An updater of a store: it takes the state as plain values. */
    private static @Nullable Ty stateOf(@Nullable Ty store) {
        Ty state = state(store);
        return state == null ? null : callback(state);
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
        List<Node> args = Types.arguments(owner);
        Ty before = features(types, owner, args.subList(0, args.indexOf(call)));
        return before == null ? null : callback(before);
    }

    // ---- members and methods of library values

    static @Nullable Ty member(Types types, Ty.Ext e, String name) {
        Ty a = e.arg(0);
        return switch (e.name()) {
            case "Record" -> e.arg(1);
            case "ElementRef" -> when("nativeElement", name, a);
            case "ComponentFixture" -> fixtureMember(a, name);
            case "ComponentRef" -> when("instance", name, a);
            case "QueryList" -> queryListMember(types, e, name);
            case "library:input", "library:model", "library:viewChild", "library:contentChild" ->
                    when("required", name, e);
            default -> null;
        };
    }

    /** What a QueryList holds besides the array methods: its ends, size, changes and copies. */
    private static @Nullable Ty queryListMember(Types types, Ty.Ext e, String name) {
        return switch (name) {
            case "first", "last" -> e.arg(0);
            case "length" -> Types.ext("number");
            case "changes" -> types.library("rxjs", "Observable", List.of(e));
            default -> null;
        };
    }

    /** The type, when the name is the one a value answers to. */
    private static @Nullable Ty when(String wanted, String name, @Nullable Ty type) {
        return wanted.equals(name) ? type : null;
    }

    private static @Nullable Ty fixtureMember(@Nullable Ty a, String name) {
        if ("componentInstance".equals(name)) {
            return a;
        }
        return when("componentRef", name, Types.ext("ComponentRef", a));
    }

    /** What a method of a library value gives; null when the table has no answer. */
    static @Nullable Ty call(
            Types types, @Nullable Ty on, String name, Node call, List<Node> args) {
        if (on instanceof Ty.Union u) {
            Ty out = null;
            for (Ty t : u.of()) {
                out = Types.union(out, call(types, t, name, call, args));
            }
            return out;
        }
        if (!(Types.widened(on) instanceof Ty.Ext e)) {
            return null;
        }
        Ty a = e.arg(0);
        return switch (e.name()) {
            case "Array" -> list(types, e, name, call, args);
            case "QueryList" -> queryListCall(types, e, name, call, args);
            case "Map" -> mapCall(e, name);
            case "Set" -> setCall(a, name);
            case "Signal" -> SAME_SIGNAL.contains(name) ? e : null;
            case "Promise" -> promiseCall(types, e, name, args);
            case "Injector", "EnvironmentInjector", "library:TestBed", "TestBed" ->
                    injectorCall(types, e, name, args);
            default -> null;
        };
    }

    /** What a QueryList method gives: a copy or item of its own, else an array's answer. */
    private static @Nullable Ty queryListCall(
            Types types, Ty.Ext e, String name, Node call, List<Node> args) {
        if ("toArray".equals(name)) {
            return Types.ext("Array", e.arg(0));
        }
        if ("get".equals(name)) {
            return e.arg(0);
        }
        return list(types, new Ty.Ext("Array", e.args()), name, call, args);
    }

    private static @Nullable Ty setCall(@Nullable Ty a, String name) {
        return switch (name) {
            case "values", "keys" -> Types.ext("Array", a);
            case "entries" -> Types.ext("Array", Types.tuple(a, a));
            default -> null;
        };
    }

    private static @Nullable Ty mapCall(Ty.Ext e, String name) {
        return switch (name) {
            case "get" -> e.arg(1);
            case "values" -> Types.ext("Array", e.arg(1));
            case "keys" -> Types.ext("Array", e.arg(0));
            case "entries" -> Types.ext("Array", Types.tuple(e.arg(0), e.arg(1)));
            default -> null;
        };
    }

    private static @Nullable Ty promiseCall(Types types, Ty.Ext e, String name, List<Node> args) {
        if ("then".equals(name)) {
            return Types.ext("Promise", Types.unwrap(types.returnedBy(args, 0), "Promise"));
        }
        return "catch".equals(name) || "finally".equals(name) ? e : null;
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
        return args.isEmpty() ? null : Types.instance(types.of(args.get(0)));
    }

    private static @Nullable Ty list(
            Types types, Ty.Ext e, String name, Node call, List<Node> args) {
        if (SAME_LIST.contains(name)) {
            return e;
        }
        if (ONE_OF_LIST.contains(name)) {
            return e.arg(0);
        }
        return switch (name) {
            case "map" -> Types.ext("Array", types.returnedBy(args, 0));
            case "flatMap" -> {
                Ty r = types.returnedBy(args, 0);
                Ty in = types.element(r, null);
                yield Types.ext("Array", in == null ? r : in);
            }
            case "flat" -> Types.ext("Array", types.element(e.arg(0), null));
            case "values" -> e;
            case "entries" -> Types.ext("Array", Types.tuple(Types.ext("number"), e.arg(0)));
            case "reduce", "reduceRight" -> gathered(types, e, call, args);
            case "join" -> Types.ext("string");
            default -> null;
        };
    }

    /** What a reduce gathers: the type it writes, else the start, else an item. */
    private static @Nullable Ty gathered(Types types, Ty.Ext e, Node call, List<Node> args) {
        List<Ty> given = types.typeArguments(call);
        if (!given.isEmpty()) {
            return given.get(0);
        }
        return args.size() > 1 ? types.of(args.get(1)) : e.arg(0);
    }

    /** What a method of a library value hands to the callback at a place. */
    static @Nullable Ty argument(
            Types types, @Nullable Ty on, String name, Node call, List<Node> args, int at) {
        if (on instanceof Ty.Union u) {
            Ty out = null;
            for (Ty t : u.of()) {
                out = Types.union(out, argument(types, t, name, call, args, at));
            }
            return out;
        }
        if (!(Types.widened(on) instanceof Ty.Ext e)) {
            return null;
        }
        Ty a = e.arg(0);
        return switch (e.name()) {
            case "Array" -> listArgument(types, e, name, call, args, at);
            case "QueryList" ->
                    listArgument(types, new Ty.Ext("Array", e.args()), name, call, args, at);
            case "Set" -> "forEach".equals(name) ? callback(a, a) : when("add", name, a);
            case "Map" -> mapArgument(e, name, at);
            case "Signal" -> signalArgument(a, name);
            case "Promise" -> at == 0 ? when("then", name, callback(a)) : null;
            default -> null;
        };
    }

    private static @Nullable Ty listArgument(
            Types types, Ty.Ext e, String name, Node call, List<Node> args, int at) {
        Ty a = e.arg(0);
        if ("reduce".equals(name) || "reduceRight".equals(name)) {
            return callback(gathered(types, e, call, args), a);
        }
        if (ITEM_TAKERS.contains(name)) {
            return a;
        }
        if (SORTS.contains(name)) {
            return callback(a, a);
        }
        return at == 0 && LIST_CALLBACKS.contains(name)
                ? callback(a, Types.ext("number"), e)
                : null;
    }

    private static @Nullable Ty mapArgument(Ty.Ext e, String name, int at) {
        if ("forEach".equals(name)) {
            return callback(e.arg(1), e.arg(0));
        }
        return at == 1 ? when("set", name, e.arg(1)) : null;
    }

    private static @Nullable Ty signalArgument(@Nullable Ty a, String name) {
        if ("set".equals(name)) {
            return a;
        }
        return "update".equals(name) || "subscribe".equals(name) ? callback(a) : null;
    }
}
