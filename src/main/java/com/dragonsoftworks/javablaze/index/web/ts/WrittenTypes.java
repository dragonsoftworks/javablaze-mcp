package com.dragonsoftworks.javablaze.index.web.ts;

import com.dragonsoftworks.javablaze.index.web.ts.Project.Symbol;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** What a type written in the source stands for. */
final class WrittenTypes {

    private final Types types;
    private final Project project;

    WrittenTypes(Types types, Project project) {
        this.types = Objects.requireNonNull(types);
        this.project = Objects.requireNonNull(project);
    }

    List<Ty> typeArguments(Node call) {
        Node a = call.get("type_arguments");
        List<Ty> out = new ArrayList<>();
        if (a != null) {
            Map<String, Ty> env = types.boundAt(call);
            a.parts().forEach(p -> out.add(type(p, env)));
        }
        return out;
    }

    @Nullable Ty type(@Nullable Node t, Map<String, Ty> env) {
        return type(t, env, 0);
    }

    private @Nullable Ty type(@Nullable Node t, Map<String, Ty> env, int depth) {
        if (t == null || depth > Types.DEPTH) {
            return null;
        }
        return switch (t.kind) {
            case "type_annotation",
                    "parenthesized_type",
                    "readonly_type",
                    "asserts_annotation",
                    "opting_type_annotation" ->
                    type(t.first(), env, depth + 1);
            case "predefined_type" -> predefined(t);
            case "literal_type" -> literal(t);
            case "type_identifier" -> named(t, t.text, List.of(), env, depth);
            case "nested_type_identifier" -> nested(t, List.of(), depth);
            case "generic_type" -> generic(t, env, depth);
            case "array_type" -> new Ty.Ext("Array", Types.listOf(type(t.first(), env, depth + 1)));
            case "tuple_type" -> tuple(t, env, depth);
            case "union_type", "intersection_type" -> union(t, env, depth);
            case "function_type" -> new Ty.Fn(t, env);
            case "object_type" -> mapped(t, env, depth);
            case "conditional_type" -> conditional(t, env, depth);
            case "type_query" -> queried(t);
            case "lookup_type" -> lookup(t, env, depth);
            case "type_predicate_annotation", "type_predicate" -> Types.ext("boolean");
            default -> null;
        };
    }

    private static @Nullable Ty predefined(Node t) {
        String k = t.children.isEmpty() ? t.text : t.children.get(0).kind;
        return "any".equals(k) || "unknown".equals(k) || "object".equals(k) ? null : Types.ext(k);
    }

    private static @Nullable Ty literal(Node t) {
        Node in = t.first();
        return in == null || in.is("null", "undefined")
                ? null
                : Types.ext(in.is("string") ? "string" : in.kind);
    }

    private @Nullable Ty generic(Node t, Map<String, Ty> env, int depth) {
        List<Ty> args = new ArrayList<>();
        Node a = t.get("type_arguments");
        if (a != null) {
            a.parts().forEach(p -> args.add(type(p, env, depth + 1)));
        }
        Node name = t.get("name");
        if (!name.is("type_identifier")) {
            return nested(name, args, depth);
        }
        if (a != null && "ReturnType".equals(name.text) && !args.isEmpty()) {
            return args.get(0) instanceof Ty.Fn f ? types.returned(f) : null;
        }
        return named(t, name.text, args, env, depth);
    }

    private Ty tuple(Node t, Map<String, Ty> env, int depth) {
        List<Ty> of = new ArrayList<>();
        for (Node p : t.parts()) {
            Node in = p.get("type") != null ? p.get("type") : p;
            of.add(type(in, env, depth + 1));
        }
        return new Ty.Tuple(of);
    }

    private @Nullable Ty union(Node t, Map<String, Ty> env, int depth) {
        Ty out = null;
        for (Node p : t.parts()) {
            out = Types.union(out, type(p, env, depth + 1));
        }
        return out;
    }

    private @Nullable Ty queried(Node t) {
        Node q = t.first();
        return q == null ? null : types.of(q);
    }

    private @Nullable Ty lookup(Node t, Map<String, Ty> env, int depth) {
        List<Node> p = t.parts();
        Ty o = p.isEmpty() ? null : type(p.get(0), env, depth + 1);
        if (p.size() > 1 && p.get(1).is("type_identifier")) {
            String at = key(env.get(p.get(1).text));
            if (at != null) {
                return at(o, at);
            }
        }
        String key = p.size() < 2 ? null : p.get(1).string();
        return key == null ? types.element(o, null) : types.member(o, key);
    }

    /** What a type holds at the key a mapped type is at. */
    private @Nullable Ty at(@Nullable Ty o, String key) {
        if (key.isEmpty()) {
            return types.element(o, null);
        }
        if (!(o instanceof Ty.Tuple items)) {
            return types.member(o, key);
        }
        for (int i = 0; i < items.of().size(); i++) {
            if (key.equals(Integer.toString(i))) {
                return items.of().get(i);
            }
        }
        return null;
    }

    private @Nullable Ty nested(Node t, List<Ty> args, int depth) {
        Node module = t.get("module");
        Node name = t.get("name");
        if (module == null || name == null || !module.is("identifier")) {
            return null;
        }
        Symbol m = project.top(t.source, module.text);
        Symbol react = project.reactMember(m, name.text);
        if (react != null) {
            return symbol(react, args, depth);
        }
        if (m != null && "*".equals(m.name()) && !m.library()) {
            return symbol(project.export(m.file(), name.text), args, depth);
        }
        // Enum.MEMBER as a type
        return types.value(m) instanceof Ty.Stat s && s.decl().is("enum_declaration")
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
                    ? parameter(local, env, depth)
                    : declaredType(local, args, depth);
        }
        Symbol s = project.top(at.source, name);
        return s == null ? Library.named(name, args) : symbol(s, args, depth);
    }

    private @Nullable Ty parameter(Node local, Map<String, Ty> env, int depth) {
        Ty given = types.boundTo(local);
        if (given != null) {
            return given;
        }
        Ty byDefault = type(local.firstAt("value"), env, depth + 1);
        return byDefault != null ? byDefault : type(constraint(local), env, depth + 1);
    }

    private static @Nullable Node constraint(Node parameter) {
        return parameter.firstAt("constraint");
    }

    private @Nullable Ty symbol(@Nullable Symbol s, List<Ty> args, int depth) {
        for (Node d : project.known(s)) {
            Ty t = declaredType(d, args, depth);
            if (t != null) {
                return t;
            }
        }
        return s != null && (s.library() || Declarations.holds(s.file()))
                ? Library.named(s.name(), args)
                : null;
    }

    /** The class, interface or alias a type name stands for where it is written, or null. */
    @Nullable Node declaration(Node at, String name) {
        Node local = Scopes.local(at, name);
        List<Node> all =
                local == null ? project.known(project.top(at.source, name)) : List.of(local);
        for (Node d : all) {
            if (d.is(Scopes.CLASSES) || d.is("interface_declaration", "type_alias_declaration")) {
                return d;
            }
        }
        return null;
    }

    // ---- types made from types

    /** Stands before the key a mapped type is at, "" for any item of a list. */
    private static final String KEY = "key:";

    /** A type parameter that stands for a key. */
    static Ty keyed(String key) {
        return Types.ext(KEY + key);
    }

    private static @Nullable String key(@Nullable Ty t) {
        return t instanceof Ty.Ext e && e.name().startsWith(KEY)
                ? e.name().substring(KEY.length())
                : null;
    }

    /** An object type; one mapped over the items of a list is a list. */
    private Ty mapped(Node t, Map<String, Ty> env, int depth) {
        Ty over = mappedOver(t, env, depth);
        if (over instanceof Ty.Tuple p) {
            List<Ty> of = new ArrayList<>();
            for (int i = 0; i < p.of().size(); i++) {
                of.add(mappedAt(t, env, Integer.toString(i), depth));
            }
            return new Ty.Tuple(of);
        }
        return over instanceof Ty.Ext e && "Array".equals(e.name())
                ? Types.ext("Array", mappedAt(t, env, "", depth))
                : new Ty.Obj(t, env);
    }

    /** The type whose keys an object type is mapped over, or null. */
    @Nullable Ty mappedOver(Node t, Map<String, Ty> env) {
        return mappedOver(t, env, 0);
    }

    private @Nullable Ty mappedOver(Node t, Map<String, Ty> env, int depth) {
        Node index = t.of("index_signature");
        if (index == null) {
            return null;
        }
        Node clause = index.of("mapped_type_clause");
        Node keys = clause == null || clause.get("alias") != null ? null : clause.get("type");
        return keys != null && keys.is("index_type_query")
                ? type(keys.first(), env, depth + 1)
                : null;
    }

    /** What a mapped type holds at a key. */
    @Nullable Ty mappedAt(Node t, Map<String, Ty> env, String key) {
        return mappedAt(t, env, key, 0);
    }

    private @Nullable Ty mappedAt(Node t, Map<String, Ty> env, String key, int depth) {
        Node index = t.of("index_signature");
        Map<String, Ty> at = new HashMap<>(env);
        at.put(index.of("mapped_type_clause").get("name").text, keyed(key));
        return type(index.get("type"), at, depth + 1);
    }

    /** A condition that infers a part of a type; any other is not decided. */
    private @Nullable Ty conditional(Node t, Map<String, Ty> env, int depth) {
        Set<String> open = new HashSet<>();
        t.get("right")
                .walk(n -> {
                    if (n.is("infer_type")) {
                        open.add(n.first().text);
                    }
                });
        Ty left = open.isEmpty() ? null : type(t.get("left"), env, depth + 1);
        List<Ty> each = left instanceof Ty.Union u ? u.of() : Types.listOf(left);
        Ty out = null;
        for (Ty one : each) {
            if (one != null) {
                out = Types.union(out, decided(t, one, open, env, depth));
            }
        }
        return out;
    }

    private @Nullable Ty decided(
            Node t, Ty left, Set<String> open, Map<String, Ty> env, int depth) {
        Map<String, Ty> own = new HashMap<>(env);
        open.forEach(n -> own.put(n, null));
        if (t.get("left").is("type_identifier")) {
            own.put(t.get("left").text, left);
        }
        if (new Unifier(types, open, own, null).unify(t.get("right"), left)) {
            return type(t.get("consequence"), own, depth + 1);
        }
        // only the name of a library type tells for sure that a type is another one
        Node right = t.get("right");
        Node d = right.is("generic_type") ? declaration(t, right.textAt("name")) : null;
        boolean certain =
                right.is("generic_type") && (d == null || Declarations.holds(d.source.path));
        return certain ? type(t.get("alternative"), own, depth + 1) : null;
    }

    private @Nullable Ty declaredType(Node d, List<Ty> args, int depth) {
        if (d.is(Scopes.CLASSES) || d.is("interface_declaration", "enum_declaration")) {
            return new Ty.Inst(d, args);
        }
        return d.is("type_alias_declaration")
                ? type(d.get("value"), environment(d, args), depth + 1)
                : null;
    }

    static Map<String, Ty> environment(Node d, List<Ty> args) {
        Node params = d.get("type_parameters");
        if (params == null || args.isEmpty()) {
            return Types.NO_ENV;
        }
        Map<String, Ty> out = new HashMap<>();
        List<Node> names = params.parts();
        for (int i = 0; i < names.size() && i < args.size(); i++) {
            out.put(names.get(i).get("name").text, args.get(i));
        }
        return out;
    }
}
