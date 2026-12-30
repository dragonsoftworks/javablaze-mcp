package com.dragonsoftworks.javablaze.index.web.ts;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Which overload a call takes and what its type parameters stand for. */
final class Generics {

    private final Types types;

    Generics(Types types) {
        this.types = Objects.requireNonNull(types);
    }

    /**
     * A called function at its fitting overload, with its type parameters bound by the call: by the
     * types it writes, else by its arguments, else by what its place asks for. The asking node
     * stands in an argument and is the one being typed.
     */
    Ty.Fn instantiate(Ty.Fn g, Node call, List<Node> args, @Nullable Node asking) {
        List<Ty> given = types.typeArguments(call);
        Node best = overload(g.node(), args, given.size());
        Node params = best.get("type_parameters");
        if (params == null) {
            return new Ty.Fn(best, g.env());
        }
        Map<String, Ty> env = new HashMap<>(g.env());
        Set<String> open = names(params);
        env.keySet().removeAll(open);
        if (!given.isEmpty()) {
            env.putAll(environment(params, given));
            return new Ty.Fn(best, env);
        }
        Unifier u = new Unifier(types, open, env, asking);
        arguments(u, best, args);
        if (call.is("call_expression") && !types.apart()) {
            wanted(u, best, call, asking == null ? Set.of() : open, env);
        }
        return new Ty.Fn(best, env);
    }

    /**
     * Binds what is still open to what the place of a call asks for. One of the names that is bound
     * to an object as written takes the type of the place too, when that has one.
     */
    private void wanted(Unifier u, Node f, Node call, Set<String> names, Map<String, Ty> env) {
        Map<String, Ty> written = new HashMap<>();
        for (String n : names) {
            if (literal(env.get(n))) {
                written.put(n, env.remove(n));
            }
        }
        Node returned = Types.returnType(f);
        if (u.waits(returned)) {
            u.unify(returned, types.expected(call));
        }
        written.forEach(env::putIfAbsent);
    }

    private static boolean literal(@Nullable Ty t) {
        return t instanceof Ty.Obj o && o.node().is("object");
    }

    /** A generic function called with arguments whose types are already read. */
    Ty.Fn given(Ty.Fn g, List<Ty> args) {
        Node params = g.node().get("type_parameters");
        if (params == null) {
            return g;
        }
        Map<String, Ty> env = new HashMap<>(g.env());
        Set<String> open = names(params);
        env.keySet().removeAll(open);
        Unifier u = new Unifier(types, open, env, null);
        List<Node> ps = Scopes.parameters(g.node());
        for (int i = 0; i < ps.size() && i < args.size(); i++) {
            Node t = ps.get(i).get("type");
            if (t != null) {
                u.unify(t, args.get(i));
            }
        }
        return new Ty.Fn(g.node(), env);
    }

    /** The type arguments of a class that its constructor's arguments give, or none. */
    List<Ty> made(Node decl, List<Node> args) {
        Node params = decl.get("type_parameters");
        List<Node> constructors = Scopes.members(decl, "constructor");
        if (params == null || constructors.isEmpty() || args.isEmpty()) {
            return List.of();
        }
        Map<String, Ty> env = new HashMap<>();
        Set<String> open = names(params);
        arguments(new Unifier(types, open, env, null), constructors.get(0), args);
        return inOrder(open, env);
    }

    /** The type arguments of a class that the values bound to its inputs give, or none. */
    List<Ty> bound(Node decl, Map<String, Node> inputs, int depth) {
        Node params = decl.get("type_parameters");
        if (params == null || inputs.isEmpty() || depth > Types.DEPTH) {
            return List.of();
        }
        Map<String, Ty> env = new HashMap<>();
        Set<String> open = names(params);
        Unifier u = new Unifier(types, open, env, null);
        inputs.forEach((name, value) ->
                Bindings.taken(decl, name).forEach(t -> u.unify(t, types.of(value))));
        Node heritage = decl.of("class_heritage");
        if (heritage != null) {
            above(heritage.of("extends_clause"), inputs, depth, u);
        }
        return inOrder(open, env);
    }

    /** What the inputs of the class above give, at the type arguments it is extended with. */
    private void above(@Nullable Node ext, Map<String, Node> inputs, int depth, Unifier u) {
        if (ext == null
                || ext.get("type_arguments") == null
                || !(types.of(ext.get("value")) instanceof Ty.Stat s)) {
            return;
        }
        List<Node> args = ext.get("type_arguments").parts();
        List<Ty> given = bound(s.decl(), inputs, depth + 1);
        for (int i = 0; i < given.size() && i < args.size(); i++) {
            u.unify(args.get(i), given.get(i));
        }
    }

    private static List<Ty> inOrder(Set<String> open, Map<String, Ty> env) {
        if (env.isEmpty()) {
            return List.of();
        }
        List<Ty> out = new ArrayList<>();
        open.forEach(n -> out.add(env.get(n)));
        return out;
    }

    private static Set<String> names(Node params) {
        Set<String> out = new LinkedHashSet<>();
        params.parts().forEach(p -> out.add(p.get("name").text));
        return out;
    }

    private static Map<String, Ty> environment(Node params, List<Ty> given) {
        Map<String, Ty> out = new HashMap<>();
        List<Node> names = params.parts();
        for (int i = 0; i < names.size() && i < given.size(); i++) {
            out.put(names.get(i).get("name").text, given.get(i));
        }
        return out;
    }

    private static void arguments(Unifier u, Node f, List<Node> args) {
        List<Node> ps = Scopes.parameters(f);
        for (int i = 0; i < ps.size() && i < args.size(); i++) {
            Node t = ps.get(i).get("type");
            if (Scopes.pattern(ps.get(i)).is("rest_pattern")) {
                u.rest(t, args.subList(i, args.size()));
            } else {
                u.argument(t, args.get(i));
            }
        }
    }

    /**
     * The overload whose return is written and whose parameters take the arguments, of those that
     * do the first that has as many type parameters as the call writes. One that asks for a text in
     * an option comes into question when the call is seen to give it, or when none else does.
     */
    private Node overload(Node f, List<Node> args, int given) {
        if (f.parent == null || f.get("name") == null) {
            return f;
        }
        List<Node> all = signatures(f);
        List<Node> fitting = all.stream().filter(c -> takes(c, args)).toList();
        if (fitting.isEmpty()) {
            return all.isEmpty() ? f : all.get(all.size() - 1);
        }
        List<Node> told = fitting.stream().filter(c -> gives(args, c)).toList();
        List<Node> best = told.isEmpty() ? fitting : told;
        return best.stream()
                .filter(c -> given == 0 || parameterCount(c) == given)
                .findFirst()
                .orElseGet(() -> best.get(0));
    }

    /** Whether the arguments give each option of a signature the text it asks for. */
    private boolean gives(List<Node> args, Node f) {
        List<Node> ps = Scopes.parameters(f);
        for (int i = 0; i < ps.size(); i++) {
            Node t = ps.get(i).firstAt("type");
            Node given = i < args.size() ? args.get(i) : null;
            if (t != null && t.is("object_type") && !gives(given, Scopes.members(t))) {
                return false;
            }
        }
        return true;
    }

    private boolean gives(@Nullable Node arg, List<Node> options) {
        for (Node o : options) {
            Node asked = o.is("property_signature") ? o.firstAt("type") : null;
            String text = asked == null || o.of("?") != null ? null : asked.string();
            if (text != null && !text.equals(textAt(arg, Scopes.nameText(o.get("name"))))) {
                return false;
            }
        }
        return true;
    }

    /** The text an argument holds under a name, or null. */
    private @Nullable String textAt(@Nullable Node arg, String name) {
        List<Types.Member> found = types.members(types.of(arg), name);
        Node m = found.size() == 1 ? found.get(0).decls().get(0) : null;
        if (m == null) {
            return null;
        }
        Node value = m.is("pair") ? m.get("value") : m.firstAt("type");
        for (Node v = value; v != null; v = v.first()) {
            if (!v.is("as_expression", "satisfies_expression")) {
                return v.string();
            }
        }
        return null;
    }

    /**
     * Whether there is a parameter for each argument, and none asks a function of a text or list.
     */
    private boolean takes(Node f, List<Node> args) {
        List<Node> ps = Scopes.parameters(f);
        for (int i = 0; i < args.size() && i < ps.size(); i++) {
            Node t = ps.get(i).get("type");
            if (args.get(i).is("string", "array") && t != null && function(t.first())) {
                return false;
            }
        }
        return ps.size() >= args.size();
    }

    /** Whether a written type is that of a function, itself or by the alias it names. */
    private boolean function(Node t) {
        Node name = t.is("generic_type") ? t.get("name") : t;
        Node alias = name.is("type_identifier") ? types.declaration(name) : null;
        Node value = alias == null ? t : alias.get("value");
        return value != null && value.is("function_type");
    }

    /** The signatures written beside a function under its name. */
    private static List<Node> signatures(Node f) {
        Node owner = f.parent;
        while (owner.is("export_statement", "ambient_declaration")) {
            owner = owner.parent;
        }
        List<Node> out = new ArrayList<>();
        for (Node s : owner.children) {
            Node c = declared(s);
            if (c != null && overloads(c, f)) {
                out.add(c);
            }
        }
        return out;
    }

    private static boolean overloads(Node c, Node f) {
        return c.is("method_signature", "function_signature", "abstract_method_signature")
                && c.get("name") != null
                && c.get("name").text.equals(f.get("name").text);
    }

    private static int parameterCount(Node f) {
        return Optional.ofNullable(f.get("type_parameters")).map(p -> p.parts().size()).orElse(0);
    }

    private static @Nullable Node declared(Node statement) {
        Node c = statement;
        while (c != null && c.is("export_statement", "ambient_declaration")) {
            c = c.is("export_statement") ? c.get("declaration") : c.first();
        }
        return c;
    }
}
