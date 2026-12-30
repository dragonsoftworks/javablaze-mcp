package com.dragonsoftworks.javablaze.index.web.ts;

import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Which overload a call takes and what its type parameters stand for. */
final class Generics {

    private final Types types;

    Generics(Types types) {
        this.types = Objects.requireNonNull(types);
    }

    /**
     * A called function at its fitting overload, with its type parameters bound by the call; the
     * argument to skip is the one being typed.
     */
    Ty.Fn instantiate(Ty.Fn g, Node call, List<Node> args, @Nullable Node skip) {
        Node best = overload(g.node(), args.size());
        return new Ty.Fn(best, bind(best, g.env(), call, args, skip));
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

    private Map<String, Ty> bind(
            Node f, Map<String, Ty> env, Node call, List<Node> args, @Nullable Node skip) {
        Node params = f.get("type_parameters");
        if (params == null) {
            return env;
        }
        Map<String, Ty> out = new HashMap<>(env);
        List<Node> names = params.parts();
        List<Ty> given = types.typeArguments(call);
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
                unify(t, types.of(args.get(i)), open, out, 0);
            }
        }
        return out;
    }

    private void unify(
            @Nullable Node t, @Nullable Ty a, Set<String> open, Map<String, Ty> env, int depth) {
        if (t == null || a == null || depth > Types.DEPTH) {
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
            case "generic_type" -> unifyArguments(t, a, open, env, depth);
            case "function_type" -> unifyReturn(t, a, open, env, depth);
            default -> {}
        }
    }

    private void unifyArguments(Node t, Ty a, Set<String> open, Map<String, Ty> env, int depth) {
        String name = Library.family(t.get("name").text);
        List<Node> given = t.get("type_arguments").parts();
        List<Ty> have = argumentsOf(a, name);
        for (int i = 0; i < given.size() && i < have.size(); i++) {
            unify(given.get(i), have.get(i), open, env, depth + 1);
        }
    }

    private static List<Ty> argumentsOf(Ty a, String name) {
        if (a instanceof Ty.Ext e && e.name().equals(name)) {
            return e.args();
        }
        return a instanceof Ty.Inst i ? i.args() : List.of();
    }

    private void unifyReturn(Node t, Ty a, Set<String> open, Map<String, Ty> env, int depth) {
        if (a instanceof Ty.Fn f) {
            unify(t.get("return_type"), types.returned(f), open, env, depth + 1);
        } else if (a instanceof Ty.Ext e && "Signal".equals(e.name())) {
            unify(t.get("return_type"), e.arg(0), open, env, depth + 1);
        }
    }
}
