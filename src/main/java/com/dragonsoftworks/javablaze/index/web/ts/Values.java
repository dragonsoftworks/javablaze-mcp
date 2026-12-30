package com.dragonsoftworks.javablaze.index.web.ts;

import com.dragonsoftworks.javablaze.index.web.ts.Project.Symbol;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * What a constant expression of a project is worth: strings, arrays, objects and the functions that
 * build them. A value that cannot be told is null; a choice that cannot be told gives both sides.
 */
final class Values {

    /** A value; null stands for one that cannot be told. */
    sealed interface Value permits Str, Bool, Arr, Obj, Fun, Cls, Mod, Any {}

    record Str(String text) implements Value {}

    record Bool(boolean is) implements Value {}

    record Arr(List<Value> items) implements Value {}

    /** The field that stands for a spread whose own fields are not known. */
    static final String UNREAD_SPREAD = "...";

    /** An object as written: each field keeps its place and is read when asked. */
    record Obj(Map<String, Field> fields) implements Value {}

    /** A function with the names around it. */
    record Fun(Node node, Map<String, Value> env) implements Value {}

    /** A class; the declaration is null when only its name is known. */
    record Cls(String name, @Nullable Node decl) implements Value {}

    record Mod(String file) implements Value {}

    /** One of several: the test that picks is not known. */
    record Any(List<Value> options) implements Value {}

    /** A field of an object: the value node, or the function itself for a method. */
    record Field(Node at, Map<String, Value> env) {}

    private static final int DEPTH = 120;
    private static final int STEPS = 200_000;

    private final Project project;
    private int depth;
    private int steps;

    Values(Project project) {
        this.project = Objects.requireNonNull(project);
    }

    /** The value of an expression. */
    @Nullable Value of(@Nullable Node e, Map<String, Value> env) {
        if (e == null || depth > DEPTH || steps >= STEPS) {
            return null;
        }
        steps++;
        depth++;
        try {
            return read(e, env);
        } finally {
            depth--;
        }
    }

    private @Nullable Value read(Node e, Map<String, Value> env) {
        return switch (e.kind) {
            case "string" -> new Str(Objects.requireNonNullElse(e.string(), ""));
            case "template_string" -> template(e, env);
            case "true" -> new Bool(true);
            case "false" -> new Bool(false);
            case "array" -> new Arr(items(e, env));
            case "object" -> object(e, env);
            case "enum_declaration" -> members(e);
            case "identifier", "shorthand_property_identifier" -> name(e, env);
            case "arrow_function",
                    "function_expression",
                    "function_declaration",
                    "method_definition" ->
                    new Fun(e, env);
            case "class", "class_declaration", "abstract_class_declaration" -> cls(e);
            case "as_expression",
                    "satisfies_expression",
                    "parenthesized_expression",
                    "non_null_expression",
                    "await_expression" ->
                    of(e.first(), env);
            case "ternary_expression" -> choice(e, env);
            case "unary_expression" ->
                    e.of("!") != null && of(e.get("argument"), env) instanceof Bool b
                            ? new Bool(!b.is())
                            : null;
            case "binary_expression" -> binary(e, env);
            case "member_expression" -> member(of(e.get("object"), env), e.get("property").text);
            case "new_expression" -> {
                List<Node> args = Types.arguments(e);
                yield "Set".equals(e.get("constructor").text) && !args.isEmpty()
                        ? of(args.get(0), env)
                        : null;
            }
            case "call_expression" -> call(e, env);
            default -> null;
        };
    }

    private static Value cls(Node d) {
        return new Cls(d.textAt("name"), d);
    }

    private @Nullable Value template(Node e, Map<String, Value> env) {
        StringBuilder b = new StringBuilder();
        for (Node p : e.parts()) {
            if (!p.is("template_substitution")) {
                b.append(p.text);
                continue;
            }
            if (of(p.first(), env) instanceof Str s) {
                b.append(s.text());
            } else {
                return null;
            }
        }
        return new Str(b.toString());
    }

    private List<Value> items(Node array, Map<String, Value> env) {
        List<Value> out = new ArrayList<>();
        for (Node p : array.parts()) {
            if (p.is("spread_element")) {
                each(of(p.first(), env)).forEach(out::add);
            } else {
                out.add(of(p, env));
            }
        }
        return out;
    }

    /** The items of an array, and of every array a choice may give. */
    static Stream<Value> each(@Nullable Value v) {
        if (v instanceof Arr a) {
            return a.items().stream();
        }
        return v instanceof Any any ? any.options().stream().flatMap(Values::each) : Stream.empty();
    }

    private Value object(Node e, Map<String, Value> env) {
        Map<String, Field> out = new HashMap<>();
        for (Node p : e.parts()) {
            if (p.is("spread_element")) {
                if (of(p.first(), env) instanceof Obj o) {
                    out.putAll(o.fields());
                } else {
                    out.put(UNREAD_SPREAD, new Field(p, env));
                }
            } else if (p.is("pair")) {
                out.put(Scopes.nameText(p.get("key")), new Field(p.get("value"), env));
            } else if (Scopes.memberName(p) != null) {
                out.put(Scopes.nameText(Scopes.memberName(p)), new Field(p, env));
            }
        }
        return new Obj(out);
    }

    /** An enum as the object it is at run time; a member without a value written is not told. */
    private static Value members(Node declared) {
        Map<String, Field> out = new HashMap<>();
        for (Node p : declared.get("body").parts()) {
            if (p.is("enum_assignment")) {
                out.put(Scopes.nameText(p.get("name")), new Field(p.get("value"), Map.of()));
            }
        }
        return new Obj(out);
    }

    private @Nullable Value choice(Node e, Map<String, Value> env) {
        Value test = of(e.get("condition"), env);
        if (test instanceof Bool b) {
            return of(e.get(b.is() ? "consequence" : "alternative"), env);
        }
        return any(List.of(e.get("consequence"), e.get("alternative")), env);
    }

    private @Nullable Value any(List<Node> options, Map<String, Value> env) {
        return any(options.stream().map(o -> of(o, env)));
    }

    private static @Nullable Value any(Stream<@Nullable Value> options) {
        List<Value> known = options.filter(Objects::nonNull).toList();
        return known.isEmpty() ? null : known.size() == 1 ? known.get(0) : new Any(known);
    }

    private @Nullable Value binary(Node e, Map<String, Value> env) {
        Value a = of(e.get("left"), env);
        Value b = of(e.get("right"), env);
        String op = e.kindAt("operator");
        if ("&&".equals(op) && a instanceof Bool x) {
            return x.is() ? b : a;
        }
        if ("||".equals(op) && a instanceof Bool x) {
            return x.is() ? a : b;
        }
        if ("??".equals(op)) {
            return a;
        }
        if (!(a instanceof Str x) || !(b instanceof Str y)) {
            return null;
        }
        return switch (op) {
            case "+" -> new Str(x.text() + y.text());
            case "===", "==" -> new Bool(x.equals(y));
            case "!==", "!=" -> new Bool(!x.equals(y));
            default -> null;
        };
    }

    // ---- names

    private @Nullable Value name(Node at, Map<String, Value> env) {
        if (env.containsKey(at.text)) {
            return env.get(at.text);
        }
        Node local = Scopes.local(at, at.text);
        if (local != null) {
            return declared(local, env);
        }
        return symbol(project.top(at.source, at.text), at.text);
    }

    /** The value of a top-level name; a class whose file is not at hand keeps its name. */
    private @Nullable Value symbol(@Nullable Symbol s, String name) {
        if (s != null && !s.library() && "*".equals(s.name())) {
            return new Mod(s.file());
        }
        for (Node d : project.decls(s)) {
            Value v = declared(d, Map.of());
            if (v != null) {
                return v;
            }
        }
        boolean plain = project.decls(s).isEmpty() && Character.isUpperCase(name.charAt(0));
        return plain ? new Cls(name, null) : null;
    }

    private @Nullable Value declared(Node d, Map<String, Value> env) {
        if (!d.is("identifier")) {
            return of(d, env);
        }
        return d.parent.is("variable_declarator") ? of(d.parent.get("value"), env) : null;
    }

    /** A member of an object, a module or each side of a choice. */
    @Nullable Value member(@Nullable Value on, String name) {
        if (on instanceof Obj o) {
            Field f = o.fields().get(name);
            return f == null ? null : of(f.at(), f.env());
        }
        if (on instanceof Mod m) {
            return symbol(project.export(m.file(), name), "?");
        }
        return on instanceof Any a ? any(a.options().stream().map(v -> member(v, name))) : null;
    }

    // ---- calls

    private @Nullable Value call(Node e, Map<String, Value> env) {
        Node f = e.get("function");
        List<Node> args = Types.arguments(e);
        if (f.is("import")) {
            String spec = args.isEmpty() ? null : args.get(0).string();
            Symbol m = spec == null ? null : project.module(e.source.path, spec);
            return m == null ? null : new Mod(m.file());
        }
        if (!f.is("member_expression")) {
            return apply(of(f, env), args.stream().map(a -> of(a, env)).toList());
        }
        Node on = f.get("object");
        String name = f.get("property").text;
        if (on.is("identifier") && "Promise".equals(on.text)) {
            return args.isEmpty() ? null : of(args.get(0), env);
        }
        Value v = of(on, env);
        Value own = member(v, name);
        if (own != null) {
            return apply(own, args.stream().map(a -> of(a, env)).toList());
        }
        return v == null ? null : method(v, name, args.stream().map(a -> of(a, env)).toList());
    }

    /** The methods of strings, arrays and promises that route tables are built with. */
    private @Nullable Value method(Value on, String name, List<Value> args) {
        Value first = args.isEmpty() ? null : args.get(0);
        if ("then".equals(name)) {
            return apply(first, Collections.singletonList(on));
        }
        if (on instanceof Str s) {
            return "replace".equals(name) ? replaced(s, args) : null;
        }
        if (!(on instanceof Arr) && !(on instanceof Any)) {
            return null;
        }
        List<Value> all = each(on).toList();
        Function<Value, Value> run = v -> apply(first, Collections.singletonList(v));
        return switch (name) {
            case "map" -> arr(all.stream().map(run));
            case "flatMap" -> arr(all.stream().map(run).flatMap(Values::flat));
            case "flat" -> arr(all.stream().flatMap(Values::flat));
            case "filter" ->
                    arr(all.stream().filter(v -> !(run.apply(v) instanceof Bool b) || b.is()));
            case "concat" -> arr(Stream.concat(all.stream(), args.stream().flatMap(Values::flat)));
            case "has", "includes" ->
                    first instanceof Str && all.stream().allMatch(Str.class::isInstance)
                            ? new Bool(all.contains(first))
                            : null;
            case "slice", "reverse", "toReversed" -> on;
            default -> null;
        };
    }

    /** {@code text.replace(from, to)} with both ends told. */
    private static @Nullable Value replaced(Str text, List<Value> args) {
        if (args.size() == 2 && args.get(0) instanceof Str from && args.get(1) instanceof Str to) {
            return new Str(
                    text.text()
                            .replaceFirst(
                                    Pattern.quote(from.text()),
                                    Matcher.quoteReplacement(to.text())));
        }
        return null;
    }

    private static Stream<Value> flat(@Nullable Value v) {
        return v instanceof Arr || v instanceof Any
                ? each(v)
                : Stream.of(v).filter(Objects::nonNull);
    }

    private static Value arr(Stream<@Nullable Value> items) {
        return new Arr(items.collect(ArrayList::new, List::add, List::addAll));
    }

    /** What a function gives for the arguments; every return of a longer body counts. */
    @Nullable Value apply(@Nullable Value f, List<Value> args) {
        if (!(f instanceof Fun fn)) {
            return null;
        }
        Map<String, Value> env = new HashMap<>(fn.env());
        List<Node> parameters = Scopes.parameters(fn.node());
        for (int i = 0; i < parameters.size(); i++) {
            Value v = i < args.size() ? args.get(i) : null;
            Node otherwise = parameters.get(i).get("value");
            bind(Scopes.pattern(parameters.get(i)), v == null ? of(otherwise, env) : v, env);
        }
        Node body = fn.node().get("body");
        if (body == null || !body.is("statement_block")) {
            return of(body, env);
        }
        List<Node> returns = new ArrayList<>();
        Types.returns(body, returns);
        return any(returns, env);
    }

    private void bind(Node pattern, @Nullable Value v, Map<String, Value> env) {
        if (pattern.is("identifier")) {
            env.put(pattern.text, v);
        } else if (pattern.is("array_pattern")) {
            bindItems(pattern, v, env);
        } else if (pattern.is("object_pattern")) {
            pattern.parts().forEach(p -> bindProperty(p, v, env));
        }
    }

    private void bindItems(Node pattern, @Nullable Value v, Map<String, Value> env) {
        List<Value> items = each(v).toList();
        List<Node> parts = pattern.parts();
        for (int i = 0; i < parts.size(); i++) {
            bind(parts.get(i), i < items.size() ? items.get(i) : null, env);
        }
    }

    private void bindProperty(Node p, @Nullable Value v, Map<String, Value> env) {
        if (p.is("shorthand_property_identifier_pattern")) {
            env.put(p.text, member(v, p.text));
        } else if (p.is("pair_pattern")) {
            bind(p.get("value"), member(v, Scopes.nameText(p.get("key"))), env);
        }
    }
}
