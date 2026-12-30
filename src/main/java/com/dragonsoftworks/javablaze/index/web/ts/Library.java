package com.dragonsoftworks.javablaze.index.web.ts;

import com.dragonsoftworks.javablaze.rules.web.SignalStore;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The library calls whose result the source does not spell out: Angular's {@code inject}, signals,
 * queries and resources, RxJS operators, arrays, maps and promises. A new library is a new row
 * here.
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
                    Map.entry("QueryList", "Array"),
                    Map.entry("FormArray", "Array"),
                    Map.entry("Subject", "Observable"),
                    Map.entry("BehaviorSubject", "Observable"),
                    Map.entry("ReplaySubject", "Observable"),
                    Map.entry("EventEmitter", "Observable"),
                    Map.entry("OutputEmitterRef", "Observable"),
                    Map.entry("OutputRef", "Observable"),
                    Map.entry("ResourceRef", "Resource"),
                    Map.entry("WritableResource", "Resource"),
                    Map.entry("HttpResourceRef", "Resource"),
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
                    "NoInfer");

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
    private static final Set<String> FLATTENING =
            Set.of("switchMap", "concatMap", "mergeMap", "exhaustMap");
    private static final Set<String> HTTP =
            Set.of("get", "post", "put", "patch", "delete", "head", "options", "request", "jsonp");

    private Library() {}

    static String family(String name) {
        return FAMILIES.getOrDefault(name, name);
    }

    /** A library type as written, with its arguments. */
    static @Nullable Ty named(String name, List<Ty> args) {
        if (TRANSPARENT.contains(name)) {
            return args.isEmpty() ? null : args.get(0);
        }
        return new Ty.Ext(family(name), args);
    }

    static @Nullable Ty created(Types types, String name, List<Ty> given, List<Node> args) {
        List<Ty> of = given;
        String family = family(name);
        if (given.isEmpty() && !args.isEmpty()) {
            Ty first = types.of(args.get(0));
            if ("Set".equals(family)) {
                of = one(types.element(first, null));
            } else if ("Map".equals(family) && types.element(first, null) instanceof Ty.Tuple t) {
                of = t.of();
            } else if ("BehaviorSubject".equals(name)) {
                of = one(first);
            }
        }
        return new Ty.Ext(family, of);
    }

    private static List<Ty> one(@Nullable Ty t) {
        List<Ty> out = new ArrayList<>(1);
        out.add(t);
        return out;
    }

    private static Ty signal(@Nullable Ty t) {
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

    private static @Nullable Ty returned(Types types, @Nullable Node f) {
        if (f == null) {
            return null;
        }
        return f.is("method_definition")
                ? types.returned(new Ty.Fn(f, Map.of()))
                : types.of(f) instanceof Ty.Fn g ? types.returned(g) : null;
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
            case "linkedSignal" -> linked(types, given, args);
            case "output", "outputFromObservable" ->
                    Types.ext(
                            "Observable",
                            typed != null ? typed : Types.unwrap(first, "Observable"));
            case "resource", "rxResource" -> resource(types, typed, args);
            case "httpResource" -> Types.ext("Resource", typed);
            case "toSignal" -> signal(typed != null ? typed : Types.unwrap(first, "Observable"));
            case "toObservable" -> Types.ext("Observable", Types.unwrap(first, "Signal"));
            case "firstValueFrom", "lastValueFrom" ->
                    Types.ext("Promise", Types.unwrap(first, "Observable"));
            case "of" -> Types.ext("Observable", typed != null ? typed : first);
            case "from" -> from(first);
            case "defer" ->
                    Types.ext("Observable", Types.unwrap(types.returnedBy(args, 0), "Observable"));
            case "merge", "concat", "race" -> observable(first);
            case "untracked", "runInInjectionContext" -> ran(types, args, first);
            case SignalStore.STORE -> store(types, call);
            default -> react(types, name, args, typed, first);
        };
    }

    /** The members a signal store gathers from the feature calls it is built with. */
    private static @Nullable Ty store(Types types, Node call) {
        List<Node> members = new ArrayList<>();
        addFeatures(types, Types.arguments(call), members, 0);
        if (members.isEmpty()) {
            return null;
        }
        return new Ty.Group(ownerOf(call), List.copyOf(members));
    }

    private static Node ownerOf(Node call) {
        return call.parent != null && call.parent.is("variable_declarator") ? call.parent : call;
    }

    private static void addFeatures(Types types, List<Node> args, List<Node> out, int depth) {
        if (depth > Types.DEPTH) {
            return;
        }
        for (Node arg : args) {
            Node fn = arg.is("call_expression") ? arg.get("function") : null;
            if (fn == null || !fn.is("identifier")) {
                continue;
            }
            String name = fn.text;
            if (SignalStore.STATE.contains(name)) {
                Types.arguments(arg).forEach(a -> addState(types, a, out));
            } else if (SignalStore.COMPUTED.contains(name) || SignalStore.METHODS.contains(name)) {
                Types.arguments(arg).forEach(a -> addReturned(a, out));
            } else {
                addProjectFeature(types, fn, out, depth);
            }
        }
    }

    /** The members a project function's returned {@code signalStoreFeature} calls give. */
    private static void addProjectFeature(Types types, Node fn, List<Node> out, int depth) {
        if (!(types.of(fn) instanceof Ty.Fn f)) {
            return;
        }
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
     * The members a state feature holds: from an object, a constant or a function returning one.
     */
    private static void addState(Types types, Node n, List<Node> out) {
        addState(types, types.of(n), out, 0);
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

    private static void addReturned(Node fn, List<Node> out) {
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

    private static @Nullable Ty react(
            Types types, String name, List<Node> args, @Nullable Ty typed, @Nullable Ty first) {
        return switch (name) {
            case "useState" -> Types.tuple(state(types, args, typed, first), null);
            case "useMemo" -> typed != null ? typed : types.returnedBy(args, 0);
            case "createContext" -> Types.ext("Context", typed != null ? typed : first);
            case "useContext" ->
                    first instanceof Ty.Ext e && "Context".equals(e.name()) ? e.arg(0) : null;
            default -> null;
        };
    }

    /** What useState holds: as written, else the initial value or what its initializer gives. */
    private static @Nullable Ty state(
            Types types, List<Node> args, @Nullable Ty typed, @Nullable Ty first) {
        if (typed != null) {
            return typed;
        }
        return first instanceof Ty.Fn ? types.returnedBy(args, 0) : first;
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

    private static Ty linked(Types types, List<Ty> given, List<Node> args) {
        if (given.size() == 1) {
            return signal(given.get(0));
        }
        Node from = option(args, "computation");
        return signal(from != null ? returned(types, from) : types.returnedBy(args, 0));
    }

    private static Ty resource(Types types, @Nullable Ty typed, List<Node> args) {
        Node load =
                option(args, "stream") != null ? option(args, "stream") : option(args, "loader");
        Ty loaded = typed != null ? typed : returned(types, load);
        return Types.ext("Resource", Types.unwrap(Types.unwrap(loaded, "Observable"), "Promise"));
    }

    private static Ty from(@Nullable Ty first) {
        return Types.ext(
                "Observable",
                first instanceof Ty.Ext e && "Array".equals(e.name())
                        ? e.arg(0)
                        : Types.unwrap(Types.unwrap(first, "Promise"), "Observable"));
    }

    private static @Nullable Ty observable(@Nullable Ty t) {
        return t instanceof Ty.Ext e && "Observable".equals(e.name()) ? t : null;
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
        List<Ty> given = types.typeArguments(call);
        return switch (name) {
            case "signal", "input", "model" -> at == 0 && !given.isEmpty() ? given.get(0) : null;
            case "resource", "rxResource" ->
                    Types.ext("ResourceOptions", returned(types, option(args, "params")));
            case "linkedSignal" -> linkedOptions(types, args);
            case "of" -> given.isEmpty() ? null : given.get(0);
            default -> null;
        };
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
        List<Node> members = new ArrayList<>();
        addFeatures(types, args.subList(0, args.indexOf(call)), members, 0);
        return members.isEmpty() ? null : callback(new Ty.Group(ownerOf(owner), members));
    }

    private static Ty linkedOptions(Types types, List<Node> args) {
        Ty source = types.of(option(args, "source"));
        return Types.ext(
                "LinkedOptions",
                source instanceof Ty.Fn f ? types.returned(f) : Types.unwrap(source, "Signal"));
    }

    // ---- members and methods of library values

    static @Nullable Ty member(Types types, Ty.Ext e, String name) {
        Ty a = e.arg(0);
        return switch (e.name()) {
            case "Resource" -> resourceMember(a, name);
            case "ResourceOptions" ->
                    "stream".equals(name) || "loader".equals(name)
                            ? callback(Types.ext("ResourceParams", a))
                            : null;
            case "ResourceParams" -> "params".equals(name) || "request".equals(name) ? a : null;
            case "LinkedOptions" -> when("computation", name, callback(a));
            case "Record" -> e.arg(1);
            case "ElementRef" -> when("nativeElement", name, a);
            case "ComponentFixture" -> fixtureMember(a, name);
            case "ComponentRef" -> when("instance", name, a);
            case "library:input", "library:model", "library:viewChild", "library:contentChild" ->
                    when("required", name, e);
            default -> null;
        };
    }

    /** The type, when the name is the one a value answers to. */
    private static @Nullable Ty when(String wanted, String name, @Nullable Ty type) {
        return wanted.equals(name) ? type : null;
    }

    private static @Nullable Ty resourceMember(@Nullable Ty a, String name) {
        if ("value".equals(name)) {
            return signal(a);
        }
        return Set.of("isLoading", "error", "status").contains(name) ? signal(null) : null;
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
        if (on == null) {
            return global(types, call, name, args);
        }
        if (!(on instanceof Ty.Ext e)) {
            return null;
        }
        Ty a = e.arg(0);
        List<Ty> given = types.typeArguments(call);
        return switch (e.name()) {
            case "Array" -> list(types, e, name, args);
            case "Map" -> mapCall(e, name);
            case "Set" -> when("values", name, Types.ext("Array", a));
            case "Signal" -> SAME_SIGNAL.contains(name) ? e : null;
            case "Resource" -> when("asReadonly", name, e);
            case "Promise" -> promiseCall(types, e, name, args);
            case "Observable" -> when("asObservable", name, e);
            case "HttpClient" -> request(name, given);
            case "Injector", "EnvironmentInjector", "library:TestBed", "TestBed" ->
                    injectorCall(types, e, name, args);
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

    private static @Nullable Ty request(String name, List<Ty> given) {
        return HTTP.contains(name)
                ? Types.ext("Observable", given.isEmpty() ? null : given.get(0))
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
        return args.isEmpty() ? null : Types.instance(types.of(args.get(0)));
    }

    private static @Nullable Ty list(Types types, Ty.Ext e, String name, List<Node> args) {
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
            case "reduce" -> args.size() > 1 ? types.of(args.get(1)) : e.arg(0);
            case "join" -> Types.ext("string");
            default -> null;
        };
    }

    /** {@code Object.values(x)}, {@code Array.from(x, f)}, {@code Promise.all([...])}. */
    private static @Nullable Ty global(Types types, Node call, String name, List<Node> args) {
        Node on = call.get("function").get("object");
        if (on == null || !on.is("identifier") || args.isEmpty()) {
            return null;
        }
        Ty first = types.of(args.get(0));
        return switch (on.text + "." + name) {
            case "Object.values" -> Types.ext("Array", types.element(first, null));
            case "Object.entries" ->
                    Types.ext(
                            "Array", Types.tuple(Types.ext("string"), types.element(first, null)));
            case "Object.freeze", "Object.assign" -> first;
            case "Array.from" -> {
                Ty made = types.returnedBy(args, 1);
                yield Types.ext("Array", made != null ? made : types.element(first, null));
            }
            case "Array.of" -> Types.ext("Array", first);
            case "Promise.resolve" -> Types.ext("Promise", Types.unwrap(first, "Promise"));
            case "Promise.all" -> {
                List<Ty> of = new ArrayList<>();
                if (args.get(0).is("array")) {
                    args.get(0).parts().forEach(p -> of.add(Types.unwrap(types.of(p), "Promise")));
                    yield Types.ext("Promise", new Ty.Tuple(of));
                }
                yield Types.ext(
                        "Promise",
                        Types.ext("Array", Types.unwrap(types.element(first, null), "Promise")));
            }
            default -> null;
        };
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
        if (on == null && at == 1 && "from".equals(name)) {
            return callback(types.element(types.of(args.get(0)), null));
        }
        if (!(on instanceof Ty.Ext e)) {
            return null;
        }
        Ty a = e.arg(0);
        return switch (e.name()) {
            case "Array" -> listArgument(types, e, name, args, at);
            case "Set" -> "forEach".equals(name) ? callback(a, a) : when("add", name, a);
            case "Map" -> mapArgument(e, name, at);
            case "Signal" -> signalArgument(a, name);
            case "Resource" -> "set".equals(name) ? a : when("update", name, callback(a));
            case "Promise" -> at == 0 ? when("then", name, callback(a)) : null;
            case "Observable" -> observableArgument(a, name);
            default -> null;
        };
    }

    private static @Nullable Ty listArgument(
            Types types, Ty.Ext e, String name, List<Node> args, int at) {
        Ty a = e.arg(0);
        if ("reduce".equals(name)) {
            return callback(args.size() > 1 ? types.of(args.get(1)) : a, a);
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

    private static @Nullable Ty observableArgument(@Nullable Ty a, String name) {
        if ("subscribe".equals(name)) {
            return callback(a);
        }
        return "next".equals(name) || "emit".equals(name) ? a : null;
    }

    // ---- operators

    /** What an observable is after one operator. */
    static Ty operator(Types types, Ty in, String name, List<Node> args) {
        Ty a = in instanceof Ty.Ext e ? e.arg(0) : null;
        if ("map".equals(name)) {
            return Types.ext("Observable", types.returnedBy(args, 0));
        }
        if (FLATTENING.contains(name)) {
            return Types.ext(
                    "Observable",
                    Types.unwrap(Types.unwrap(types.returnedBy(args, 0), "Observable"), "Promise"));
        }
        if ("toArray".equals(name) || "pairwise".equals(name) || "bufferCount".equals(name)) {
            return Types.ext("Observable", Types.ext("Array", a));
        }
        if ("catchError".equals(name)) {
            return Types.ext(
                    "Observable",
                    Types.union(a, Types.unwrap(types.returnedBy(args, 0), "Observable")));
        }
        return in;
    }
}
