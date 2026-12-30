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
        Node returned = Types.returnType(best);
        if (call.is("call_expression") && u.waits(returned) && !types.apart()) {
            u.unify(returned, types.expected(call));
        }
        return new Ty.Fn(best, env);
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
     * do the first that has as many type parameters as the call writes.
     */
    private static Node overload(Node f, List<Node> args, int given) {
        if (f.parent == null || f.get("name") == null) {
            return f;
        }
        List<Node> all = signatures(f);
        List<Node> fitting = all.stream().filter(c -> takes(c, args)).toList();
        if (fitting.isEmpty()) {
            return all.isEmpty() ? f : all.get(all.size() - 1);
        }
        return fitting.stream()
                .filter(c -> given == 0 || parameterCount(c) == given)
                .findFirst()
                .orElseGet(() -> fitting.get(0));
    }

    /** Whether there is a parameter for each argument, and none asks a function of a text. */
    private static boolean takes(Node f, List<Node> args) {
        List<Node> ps = Scopes.parameters(f);
        for (int i = 0; i < args.size() && i < ps.size(); i++) {
            Node t = ps.get(i).get("type");
            if (args.get(i).is("string") && t != null && t.first().is("function_type")) {
                return false;
            }
        }
        return ps.size() >= args.size();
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
