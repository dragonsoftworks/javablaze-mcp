package com.dragonsoftworks.javablaze.index.web.ts;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Reads what open type names stand for from the types met where they are written. */
final class Unifier {

    private static final Set<String> ITERABLES =
            Set.of("Iterable", "ArrayLike", "IterableIterator", "Iterator");

    private final Types types;
    private final Set<String> open;
    private final Map<String, Ty> env;
    private final @Nullable Node asking;
    private final int depth;

    /**
     * Fills the environment for the open names. The node that asks for its type from the call is
     * not read, nor is what waits for it.
     */
    Unifier(Types types, Set<String> open, Map<String, Ty> env, @Nullable Node asking) {
        this(types, open, env, asking, 0);
    }

    private Unifier(
            Types types, Set<String> open, Map<String, Ty> env, @Nullable Node asking, int depth) {
        this.types = Objects.requireNonNull(types);
        this.open = Objects.requireNonNull(open);
        this.env = Objects.requireNonNull(env);
        this.asking = asking;
        this.depth = depth;
    }

    /** Whether a written type names something still open. */
    boolean waits(@Nullable Node t) {
        if (t == null) {
            return false;
        }
        if (t.is("type_identifier") && open.contains(t.text) && env.get(t.text) == null) {
            return true;
        }
        for (Node c : t.children) {
            if (waits(c)) {
                return true;
            }
        }
        return false;
    }

    /** An argument, or a part of one, at a parameter's written type. */
    boolean argument(@Nullable Node t, Node given) {
        if (!waits(t)) {
            return false;
        }
        if (given.is("string") && asksKey(t.is("type_annotation") ? t.first() : t)) {
            return unify(t, WrittenTypes.keyed(given.string()));
        }
        if (asking == null) {
            return unify(t, types.of(given));
        }
        if (within(asking, given)) {
            return given.is("object")
                    && given != asking
                    && unify(t, new Ty.Obj(given, Types.NO_ENV));
        }
        // what comes after the asking node may wait for it
        if (given.start > asking.start) {
            return !untyped(given) && unify(t, types.apart(given));
        }
        return unify(t, types.of(given));
    }

    /** Whether a type is a parameter that stands for a key of another type. */
    private static boolean asksKey(Node t) {
        Node parameter = t.is("type_identifier") ? Scopes.local(t, t.text) : null;
        if (parameter == null) {
            return false;
        }
        Node constraint = parameter.firstAt("constraint");
        return constraint != null && constraint.is("index_type_query");
    }

    /** The arguments a rest parameter takes: each may give an open name a type of its own. */
    void rest(@Nullable Node t, List<Node> given) {
        Node item = t == null ? null : t.is("type_annotation") ? t.first() : t;
        if (item == null || !item.is("array_type")) {
            return;
        }
        Map<String, Ty> found = new HashMap<>();
        for (Node g : given) {
            Map<String, Ty> own = new HashMap<>(env);
            new Unifier(types, open, own, asking, depth + 1).argument(item.first(), g);
            own.forEach((k, v) -> {
                if (env.get(k) == null && v != null) {
                    found.merge(k, v, TyValues::union);
                }
            });
        }
        env.putAll(found);
    }

    private static boolean within(Node n, Node around) {
        for (Node p = n; p != null; p = p.parent) {
            if (p == around) {
                return true;
            }
        }
        return false;
    }

    /** Whether a function in there takes a parameter without a type of its own. */
    private static boolean untyped(Node n) {
        return n.is(Scopes.FUNCTIONS)
                        && Scopes.parameters(n).stream().anyMatch(p -> p.get("type") == null)
                || n.children.stream().anyMatch(Unifier::untyped);
    }

    /** Binds what a written type names to the parts of a type; true when the two have one shape. */
    boolean unify(@Nullable Node t, @Nullable Ty a) {
        if (t == null || a == null || depth > Types.DEPTH) {
            return false;
        }
        if (t.is("type_identifier") && open.contains(t.text)) {
            env.putIfAbsent(t.text, a);
            return true;
        }
        if (a instanceof Ty.Union u && !t.is("union_type")) {
            return each(t, u);
        }
        return switch (t.kind) {
            case "type_annotation", "parenthesized_type", "readonly_type", "infer_type" ->
                    unify(t.first(), a);
            case "union_type" -> union(t, a);
            case "intersection_type" -> all(t.parts(), a);
            case "array_type" -> external("Array", List.of(t.first()), a);
            case "tuple_type" -> tuple(t, a);
            case "generic_type" -> generic(t, a);
            case "function_type" -> function(t, a);
            case "constructor_type" ->
                    unify(
                            t.get("type"),
                            a instanceof Ty.Fn f && f.node().is("constructor_type")
                                    ? types.returned(f)
                                    : TyValues.instance(a));
            case "object_type" -> mapped(t, a) || members(t, a);
            case "conditional_type" -> all(List.of(t.get("consequence"), t.get("alternative")), a);
            case "lookup_type" -> item(t, a);
            default -> false;
        };
    }

    /** Stands behind the name of an open list for one item of it. */
    private static final String ITEM = "[]";

    /** What {@code T[K]} is, for a {@code T} that is open. */
    private boolean item(Node t, Ty a) {
        Node of = t.first();
        if (!of.is("type_identifier") || !open.contains(of.text)) {
            return false;
        }
        env.putIfAbsent(of.text + ITEM, a);
        return true;
    }

    /** A list where a type is mapped over {@code keyof T}: {@code T} is the list it came from. */
    private boolean mapped(Node t, Ty a) {
        Node index = t.of("index_signature");
        Node clause = index == null ? null : index.of("mapped_type_clause");
        Node keys = clause == null ? null : clause.get("type");
        Node of = keys != null && keys.is("index_type_query") ? keys.first() : null;
        if (of == null || !of.is("type_identifier") || !open.contains(of.text)) {
            return false;
        }
        if (a instanceof Ty.Tuple list) {
            List<Ty> from = new ArrayList<>();
            list.of().forEach(i -> from.add(mappedFrom(index, of.text, i)));
            env.putIfAbsent(of.text, new Ty.Tuple(from));
            return true;
        }
        if (!(a instanceof Ty.Ext e) || !"Array".equals(e.name())) {
            return false;
        }
        env.putIfAbsent(of.text, Types.ext("Array", mappedFrom(index, of.text, e.arg(0))));
        return true;
    }

    private @Nullable Ty mappedFrom(Node index, String list, @Nullable Ty item) {
        Map<String, Ty> own = new HashMap<>(env);
        new Unifier(types, open, own, asking, depth + 1).unify(index.get("type"), item);
        Ty from = own.remove(list + ITEM);
        own.forEach(env::putIfAbsent);
        return from;
    }

    /** One of several types: each gives its part. */
    private boolean each(Node t, Ty.Union u) {
        Map<String, Ty> found = new HashMap<>();
        boolean hit = false;
        for (Ty x : u.of()) {
            Map<String, Ty> own = new HashMap<>(env);
            hit |= new Unifier(types, open, own, asking, depth + 1).unify(t, x);
            own.forEach((k, v) -> {
                if (env.get(k) == null && v != null) {
                    found.merge(k, v, TyValues::union);
                }
            });
        }
        env.putAll(found);
        return hit;
    }

    private boolean all(List<Node> parts, Ty a) {
        boolean hit = false;
        for (Node p : parts) {
            hit |= unify(p, a);
        }
        return hit;
    }

    /** A bare name in a union stands for what no other part takes. */
    private boolean union(Node t, Ty a) {
        boolean hit = false;
        for (Node p : t.parts()) {
            hit |= !bare(p) && unify(p, a);
        }
        if (hit) {
            return true;
        }
        for (Node p : t.parts()) {
            hit |= bare(p) && unify(p, a);
        }
        return hit;
    }

    private boolean bare(Node p) {
        return p.is("type_identifier") && open.contains(p.text)
                || p.is("union_type") && p.parts().stream().anyMatch(this::bare);
    }

    private boolean tuple(Node t, Ty a) {
        List<Node> parts = t.parts();
        for (int i = 0; i < parts.size(); i++) {
            Node p = parts.get(i);
            Node in = p.get("type") != null ? p.get("type") : p;
            if (a instanceof Ty.Tuple x) {
                unify(in, i < x.of().size() ? x.of().get(i) : null);
            } else if (a instanceof Ty.Ext e && "Array".equals(e.name())) {
                unify(in, e.arg(0));
            } else {
                return false;
            }
        }
        return true;
    }

    private boolean generic(Node t, Ty a) {
        Node name = t.get("name");
        Node arguments = t.get("type_arguments");
        if (arguments == null || "NoInfer".equals(name.text)) {
            return false;
        }
        List<Node> given = arguments.parts();
        String simple = name.is("type_identifier") ? name.text : name.textAt("name");
        if (Library.transparent(simple)) {
            return unify(given.get(0), a);
        }
        Node d = types.declaration(name);
        if (d == null) {
            return external(Library.family(simple), given, a);
        }
        if (d.is("type_alias_declaration")) {
            return through(d, given, u -> u.unify(d.get("value"), a));
        }
        Ty.Inst have = types.as(a, d);
        if (have != null) {
            return pairs(given, have.args());
        }
        if (d.is("interface_declaration") && !(a instanceof Ty.Ext)) {
            return through(d, given, u -> u.members(d, a));
        }
        return false;
    }

    private boolean pairs(List<Node> given, List<Ty> have) {
        for (int i = 0; i < given.size() && i < have.size(); i++) {
            unify(given.get(i), have.get(i));
        }
        return true;
    }

    private interface Step {
        boolean in(Unifier inner);
    }

    /** Unifies inside a declaration with type parameters, then takes over what those stand for. */
    private boolean through(Node d, List<Node> given, Step step) {
        Node params = d.get("type_parameters");
        List<String> names =
                params == null
                        ? List.of()
                        : params.parts().stream().map(p -> p.get("name").text).toList();
        Map<String, Ty> own = new HashMap<>();
        boolean hit = step.in(new Unifier(types, Set.copyOf(names), own, asking, depth + 1));
        for (int i = 0; i < given.size() && i < names.size(); i++) {
            unify(given.get(i), own.get(names.get(i)));
        }
        return hit;
    }

    /** A type of a library no declaration describes, by its name. */
    private boolean external(String name, List<Node> given, Ty a) {
        Ty wide = TyValues.widened(a);
        if (ITERABLES.contains(name)) {
            boolean list =
                    wide instanceof Ty.Ext e
                            && Set.of(
                                            "Array",
                                            "QueryList",
                                            "Set",
                                            "Map",
                                            "Generator",
                                            "IterableIterator")
                                    .contains(e.name());
            return list && (unify(given.get(0), types.element(wide, null)) || true);
        }
        if ("StateSource".equals(name)) {
            return unify(given.get(0), state(a));
        }
        if ("Record".equals(name) && given.size() > 1 && !(wide instanceof Ty.Ext)) {
            return unify(given.get(1), values(a));
        }
        return wide instanceof Ty.Ext e && e.name().equals(name) && pairs(given, e.args());
    }

    /** The state a signal store or a signal state holds, or null. */
    private @Nullable Ty state(Ty a) {
        return a instanceof Ty.Obj o ? types.mappedOver(o.node(), o.env()) : Library.state(a);
    }

    /** What the keys of an object hold, one type for all. */
    private @Nullable Ty values(Ty a) {
        if (!(a instanceof Ty.Obj o) || !o.node().is("object")) {
            return types.element(a, null);
        }
        Ty out = null;
        for (Node m : o.node().children) {
            if (m.is("pair")) {
                out = TyValues.union(out, types.of(m.get("value")));
            } else if (m.is("shorthand_property_identifier")) {
                out = TyValues.union(out, types.of(m));
            } else if (m.is("spread_element") && types.of(m.first()) instanceof Ty spread) {
                out = TyValues.union(out, values(spread));
            }
        }
        return out;
    }

    /** A function type or a signature: the parameters a function writes, then what it gives. */
    private boolean function(Node t, Ty a) {
        Node returned = Types.returnType(t);
        Ty.Fn f = types.callable(a, "call_signature");
        if (f == null) {
            return false;
        }
        List<Node> ps = Scopes.parameters(t);
        for (int i = 0; i < ps.size(); i++) {
            if (waits(ps.get(i).get("type"))) {
                unify(ps.get(i).get("type"), types.parameter(f, i));
            }
        }
        if (waits(returned)) {
            unify(returned, types.returned(f));
        }
        return true;
    }

    /** The members of an interface or an object type against those a value has. */
    private boolean members(Node owner, Ty a) {
        if (a instanceof Ty.Obj o && o.node().is("object")) {
            return literal(owner, o.node());
        }
        Node makes = signature(owner, "construct_signature");
        if (a instanceof Ty.Stat && makes != null) {
            return unify(Types.returnType(makes), TyValues.instance(a));
        }
        boolean hit = false;
        for (Node m : Scopes.members(owner)) {
            Node name = Scopes.memberName(m);
            if (name != null && waits(m)) {
                hit |= member(m, types.member(a, Scopes.nameText(name)));
            }
        }
        Node index = indexed(owner);
        return index == null ? hit : hit | unify(index.get("type"), values(a));
    }

    /** The first signature of a kind in an interface or an object type, or null. */
    private static @Nullable Node signature(Node owner, String kind) {
        return Objects.requireNonNullElse(owner.get("body"), owner).of(kind);
    }

    private static @Nullable Node indexed(Node owner) {
        Node index = signature(owner, "index_signature");
        return index == null || index.of("mapped_type_clause") != null ? null : index;
    }

    private boolean member(Node declared, @Nullable Ty a) {
        return declared.is("method_signature")
                ? a != null && function(declared, a)
                : unify(declared.get("type"), a);
    }

    /** An object as written, member by member, so that one callback feeds the next. */
    private boolean literal(Node owner, Node object) {
        boolean hit = false;
        for (Node m : object.children) {
            if (m.is("spread_element")) {
                hit |= members(owner, types.of(m.first()));
                continue;
            }
            Node name = m.named ? Scopes.memberName(m) : null;
            List<Node> declared =
                    name == null ? List.of() : Scopes.members(owner, Scopes.nameText(name));
            if (!declared.isEmpty()) {
                hit = true;
                written(declared.get(0), m);
            }
        }
        Node index = indexed(owner);
        return index == null
                ? hit
                : unify(index.get("type"), values(new Ty.Obj(object, Types.NO_ENV)));
    }

    /** A member of an object literal at the declared one of its name. */
    private void written(Node declared, Node m) {
        if (m.is("method_definition")) {
            boolean waiting = asking != null && (asking == m || m.start > asking.start);
            if (!waiting || !within(asking, m) && !untyped(m)) {
                member(declared, new Ty.Fn(m, Types.NO_ENV));
            }
            return;
        }
        Node value = m.is("pair") ? m.get("value") : m;
        if (declared.is("property_signature")) {
            argument(declared.get("type"), value);
        } else if (asking == null || !within(asking, value)) {
            member(declared, types.of(value));
        }
    }
}
