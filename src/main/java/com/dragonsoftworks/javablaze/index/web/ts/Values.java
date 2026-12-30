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
    sealed interface Value permits Str, Num, Bool, Arr, Obj, Fun, Cls, Mod, Any {}

    record Str(String text) implements Value {}

    record Num(long is) implements Value {}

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

    /** How many texts one expression may stand for. */
    private static final int TEXTS = 12;

    private static final int STEPS = 200_000;
    private static final String[] PATTERNS = {
        "object_pattern",
        "array_pattern",
        "pair_pattern",
        "object_assignment_pattern",
        "assignment_pattern",
        "rest_pattern"
    };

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
            case "number" -> e.text.matches("\\d{1,9}") ? new Num(Long.parseLong(e.text)) : null;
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
            case "unary_expression" -> unary(e, env);
            case "binary_expression" -> binary(e, env);
            case "member_expression" -> member(of(e.get("object"), env), e.get("property").text);
            case "new_expression" -> {
                List<Node> args = TyValues.arguments(e);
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
        Value out = new Str("");
        for (Node p : e.parts()) {
            out = plus(out, p.is("template_substitution") ? of(p.first(), env) : new Str(p.text));
        }
        return out;
    }

    /** Two texts as one; of several each with each, null when one cannot be told. */
    private static @Nullable Value plus(@Nullable Value a, @Nullable Value b) {
        List<String> left = texts(a);
        List<String> right = texts(b);
        if (left.isEmpty() || right.isEmpty() || left.size() * right.size() > TEXTS) {
            return null;
        }
        List<Value> all = new ArrayList<>();
        left.forEach(x -> right.forEach(y -> all.add(new Str(x + y))));
        return a instanceof Any || b instanceof Any ? new Any(all) : all.get(0);
    }

    /** The texts a value may stand for, none when one of them cannot be told. */
    static List<String> texts(@Nullable Value v) {
        if (v instanceof Any a) {
            List<List<String>> all = a.options().stream().map(Values::texts).toList();
            return all.stream().anyMatch(List::isEmpty)
                    ? List.of()
                    : all.stream().flatMap(List::stream).distinct().toList();
        }
        if (v instanceof Num n) {
            return List.of(Long.toString(n.is()));
        }
        return v instanceof Str s ? List.of(s.text()) : List.of();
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
        Boolean test = truth(of(e.get("condition"), env));
        if (test != null) {
            return of(e.get(test ? "consequence" : "alternative"), env);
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

    /** Whether a condition takes a value as true; null when that cannot be told. */
    private static @Nullable Boolean truth(@Nullable Value v) {
        if (unread(v) || v instanceof Any) {
            return null;
        }
        return switch (v) {
            case Bool b -> b.is();
            case Str s -> !s.text().isEmpty();
            case Num n -> n.is() != 0;
            default -> true;
        };
    }

    /** Whether nothing is known of a value: a name from a library may be no class. */
    private static boolean unread(@Nullable Value v) {
        return v == null || v instanceof Cls c && c.decl() == null;
    }

    private @Nullable Value unary(Node e, Map<String, Value> env) {
        Value v = of(e.get("argument"), env);
        if (e.of("-") != null) {
            return v instanceof Num n ? new Num(-n.is()) : null;
        }
        Boolean test = e.of("!") == null ? null : truth(v);
        return test == null ? null : new Bool(!test);
    }

    private @Nullable Value binary(Node e, Map<String, Value> env) {
        Value a = of(e.get("left"), env);
        Value b = of(e.get("right"), env);
        return switch (e.kindAt("operator")) {
            case "&&" -> and(a, b);
            case "||" -> or(a, b);
            case "??" -> unread(a) ? either(a, b) : a;
            case "+" -> a instanceof Num && b instanceof Num ? null : plus(a, b);
            case "===", "==" -> same(a, b, true);
            case "!==", "!=" -> same(a, b, false);
            default -> null;
        };
    }

    private static @Nullable Value and(@Nullable Value a, @Nullable Value b) {
        Boolean test = truth(a);
        if (test == null) {
            return either(null, b);
        }
        return test ? b : a;
    }

    private static @Nullable Value or(@Nullable Value a, @Nullable Value b) {
        Boolean test = truth(a);
        if (test == null) {
            return either(a, b);
        }
        return test ? a : b;
    }

    /** One of the two, which one is not known: no test on it can be told, even with one side. */
    private static @Nullable Value either(@Nullable Value a, @Nullable Value b) {
        List<Value> known = Stream.<@Nullable Value>of(a, b).filter(Objects::nonNull).toList();
        return known.isEmpty() ? null : new Any(known);
    }

    private static @Nullable Value same(@Nullable Value a, @Nullable Value b, boolean wanted) {
        boolean plain = a instanceof Str || a instanceof Num || a instanceof Bool;
        return plain && b != null && a.getClass() == b.getClass()
                ? new Bool(a.equals(b) == wanted)
                : null;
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
        if (!d.is("identifier", "shorthand_property_identifier_pattern")) {
            return of(d, env);
        }
        Node up = d.parent;
        while (up.is(PATTERNS)) {
            up = up.parent;
        }
        if (!up.is("variable_declarator")) {
            return null;
        }
        Map<String, Value> bound = new HashMap<>();
        bind(up.get("name"), of(up.get("value"), env), bound, env);
        return bound.get(d.text);
    }

    /** An item of an array, or of each side of a choice. */
    private static @Nullable Value item(@Nullable Value on, int at) {
        if (on instanceof Arr a) {
            return at < a.items().size() ? a.items().get(at) : null;
        }
        return on instanceof Any a ? any(a.options().stream().map(v -> item(v, at))) : null;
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
        List<Node> args = TyValues.arguments(e);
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
            case "slice" -> sliced(on, args);
            case "reverse", "toReversed" -> on;
            default -> null;
        };
    }

    /** The items between two places, counted from the end when negative; all when not told. */
    private static Value sliced(Value on, List<Value> args) {
        if (on instanceof Any a) {
            return new Any(a.options().stream().map(v -> sliced(v, args)).toList());
        }
        if (!(on instanceof Arr a)) {
            return on;
        }
        int size = a.items().size();
        int end = place(args, 1, size, size);
        return new Arr(a.items().subList(Math.min(place(args, 0, size, 0), end), end));
    }

    /** The place an argument tells in a list, or the one that stands for none. */
    private static int place(List<Value> args, int at, int size, int none) {
        if (at < args.size() && args.get(at) instanceof Num n) {
            return Math.clamp(n.is() < 0 ? size + n.is() : n.is(), 0, size);
        }
        return none;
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
            bind(Scopes.pattern(parameters.get(i)), v == null ? of(otherwise, env) : v, env, env);
        }
        Node body = fn.node().get("body");
        if (body == null || !body.is("statement_block")) {
            return of(body, env);
        }
        List<Node> returns = new ArrayList<>();
        TyValues.returns(body, returns);
        return any(returns, env);
    }

    /** Gives each name of a pattern its value; defaults are read with the names around. */
    private void bind(
            Node pattern, @Nullable Value v, Map<String, Value> into, Map<String, Value> around) {
        switch (pattern.kind) {
            case "identifier", "shorthand_property_identifier_pattern" -> into.put(pattern.text, v);
            case "assignment_pattern", "object_assignment_pattern" ->
                    bind(
                            pattern.get("left"),
                            v == null ? of(pattern.get("right"), around) : v,
                            into,
                            around);
            case "array_pattern" -> bindItems(pattern, v, into, around);
            case "object_pattern" -> pattern.parts().forEach(p -> bindProperty(p, v, into, around));
            // what a rest takes is not told, and hides the same name further out
            default -> Scopes.bound(pattern).forEach(n -> into.put(n.text, null));
        }
    }

    private void bindItems(
            Node pattern, @Nullable Value v, Map<String, Value> into, Map<String, Value> around) {
        int at = 0;
        for (Node c : pattern.children) {
            if (c.is(",")) {
                // a place may be left empty: [, second]
                at++;
            } else if (c.named && !c.is("comment")) {
                bind(c, item(v, at), into, around);
            }
        }
    }

    private void bindProperty(
            Node p, @Nullable Value v, Map<String, Value> into, Map<String, Value> around) {
        if (p.is("pair_pattern")) {
            bind(p.get("value"), member(v, Scopes.nameText(p.get("key"))), into, around);
        } else if (p.is("rest_pattern")) {
            bind(p, null, into, around);
        } else {
            bind(p, member(v, Scopes.bound(p).get(0).text), into, around);
        }
    }
}
