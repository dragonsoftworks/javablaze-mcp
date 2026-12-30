package com.dragonsoftworks.javablaze.index.web.ts;

import com.dragonsoftworks.javablaze.index.web.ts.Project.Symbol;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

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
            a.parts().forEach(p -> out.add(type(p, Types.NO_ENV)));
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
            case "type_annotation", "parenthesized_type", "readonly_type", "asserts_annotation" ->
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
            case "object_type" -> new Ty.Obj(t, env);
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
        String key = p.size() < 2 ? null : p.get(1).string();
        return key == null ? types.element(o, null) : types.member(o, key);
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
            return Library.named(react.name(), args);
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
        return s == null || s.library()
                ? Library.named(s == null ? name : s.name(), args)
                : symbol(s, args, depth);
    }

    private @Nullable Ty parameter(Node local, Map<String, Ty> env, int depth) {
        Ty given = types.boundTo(local);
        return given != null ? given : type(constraint(local), env, depth + 1);
    }

    private static @Nullable Node constraint(Node parameter) {
        return parameter.firstAt("constraint");
    }

    private @Nullable Ty symbol(@Nullable Symbol s, List<Ty> args, int depth) {
        if (s != null && s.library()) {
            return Library.named(s.name(), args);
        }
        for (Node d : project.decls(s)) {
            Ty t = declaredType(d, args, depth);
            if (t != null) {
                return t;
            }
        }
        return null;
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
