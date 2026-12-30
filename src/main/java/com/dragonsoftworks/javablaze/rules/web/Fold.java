package com.dragonsoftworks.javablaze.rules.web;

import com.dragonsoftworks.javablaze.model.web.WebNode;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Folds a web expression (string, {@code +}, template literal, constant name) to its string, or to
 * the few strings it can have. {@link #fold} gives null when any part cannot be read or has a
 * choice: no partial path is ever reported.
 */
public final class Fold {

    /** The scope that knows no name. */
    private static final class Nothing implements Scope {
        @Override
        public @Nullable String value(String name) {
            return null;
        }

        @Override
        public @Nullable String member(String object, String property) {
            return null;
        }
    }

    /** Where the names of an open fold come from: each gives the strings it can hold, or none. */
    public interface Values {
        /** The strings a name can hold. */
        List<String> values(String name);

        /**
         * The strings {@code object.property} can hold (a namespace import, a barrel, a class,
         * {@code this}, or a chain of names {@code a.b}).
         */
        List<String> members(String object, String property);

        /**
         * The strings a call of {@code callee} ({@code f}, {@code object.f} or {@code this.f}) can
         * give for these arguments.
         */
        List<String> calls(String callee, List<String> args);

        /** The same, with the argument nodes the values were folded from. */
        default List<String> calls(String callee, List<String> args, List<WebNode> nodes) {
            return calls(callee, args);
        }

        /** What an open fold puts for a part it cannot read. */
        default String unread(WebNode part) {
            return ANY;
        }
    }

    /** The names that hold one string: the constants of a file, its imports included. */
    public interface Scope extends Values {
        /** Nothing is known. */
        Scope NONE = new Nothing();

        /** The string a constant name holds, or null. */
        @Nullable String value(String name);

        /** The string held by {@code object.property}, or null. */
        @Nullable String member(String object, String property);

        @Override
        default List<String> values(String name) {
            return one(value(name));
        }

        @Override
        default List<String> members(String object, String property) {
            return one(member(object, property));
        }

        @Override
        default List<String> calls(String callee, List<String> args) {
            return List.of();
        }
    }

    private Fold() {}

    /** What an unknown part of a path stands for in {@link #foldOpen}: any one segment text. */
    public static final String ANY = "{}";

    /** Stands for a value that is not known but may be a base URL (an environment constant). */
    public static final String BASE = "\u0004";

    /** How many values of one expression are followed. */
    public static final int LIMIT = 4;

    /** The string the node stands for, or null when any part is unknown. */
    public static @Nullable String fold(WebNode node, Scope scope) {
        List<String> all = fold(node, scope, false);
        return all.size() == 1 ? all.get(0) : null;
    }

    /**
     * The strings the node can stand for, equal ones once: one, or one for each side of a choice in
     * it. A part that is not known becomes {@link #ANY}, or what the scope puts for it: for URLs,
     * where the literal parts still tell the path. Empty only for a fragment that cannot be read.
     */
    public static List<String> foldOpen(WebNode node, Values scope) {
        return fold(node, scope, true);
    }

    private static List<String> fold(WebNode node, Values scope, boolean open) {
        List<String> known = known(node, scope, open);
        return known.isEmpty() && open && !"string".equals(node.kind())
                ? List.of(scope.unread(node))
                : known;
    }

    private static List<String> one(@Nullable String text) {
        return text == null ? List.of() : List.of(text);
    }

    private static List<String> known(WebNode node, Values scope, boolean open) {
        WebNode frozen = frozen(node);
        if (frozen != null) {
            return fold(frozen, scope, open);
        }
        switch (node.kind()) {
            case "string":
                return one(text(node.children()));
            case "template_string":
                return template(node, scope, open);
            case "binary_expression":
                return fallback(node)
                        ? choice(node, "left", "right", scope, open)
                        : plus(node, scope, open);
            case "ternary_expression":
                return choice(node, "consequence", "alternative", scope, open);
            case "identifier", "shorthand_property_identifier":
                return node.text() == null ? List.of() : scope.values(node.text());
            case "member_expression":
                return member(node, scope);
            case "subscript_expression":
                return subscript(node, scope, open);
            case "call_expression":
                return call(node, scope, open);
            default:
                WebNode in = unwrap(node);
                return in == node ? List.of() : fold(in, scope, open);
        }
    }

    // ---- choices

    /** What both sides of a choice can be; only an open fold follows one. */
    private static List<String> choice(
            WebNode node, String one, String other, Values scope, boolean open) {
        WebNode left = node.child(one);
        WebNode right = node.child(other);
        if (!open || left == null || right == null) {
            return List.of();
        }
        List<String> all = new ArrayList<>(fold(left, scope, true));
        all.addAll(fold(right, scope, true));
        return either(all);
    }

    /**
     * The values of a choice. An unknown base counts for nothing beside a value of this origin, and
     * an unknown part for nothing beside an unknown base alone.
     */
    public static List<String> either(List<String> all) {
        boolean stays = all.stream().anyMatch(Fold::stays);
        String left = stays || !all.contains(BASE) ? BASE : ANY;
        // what is known goes first: the limit cuts the rest
        return limited(
                Stream.concat(
                        all.stream().filter(v -> !unknown(v)),
                        all.stream().filter(v -> unknown(v) && !v.equals(left))));
    }

    /** The values that count where a URL starts: an unknown one only when no other is known. */
    public static List<String> certain(List<String> all) {
        return all.size() > 1 && all.stream().anyMatch(Fold::stays)
                ? all.stream().filter(v -> !unknown(v)).toList()
                : all;
    }

    /** The values that count as a whole URL: as {@link #certain}, and a blank one only alone. */
    public static List<String> urls(List<String> all) {
        List<String> stated = all.stream().filter(v -> !v.isEmpty()).toList();
        return certain(stated.isEmpty() ? all : stated);
    }

    private static boolean unknown(String value) {
        return ANY.equals(value) || BASE.equals(value);
    }

    private static boolean stays(String value) {
        return !unknown(value) && HttpRules.sameOrigin(value) != null;
    }

    private static List<String> limited(Stream<String> values) {
        return values.distinct().limit(LIMIT).toList();
    }

    /** Each head with each tail. */
    private static List<String> joined(List<String> heads, List<String> tails) {
        if (heads.size() == 1 && tails.size() == 1) {
            return List.of(heads.get(0) + tails.get(0));
        }
        return limited(
                heads.stream()
                        .flatMap(h ->
                                (h.isEmpty() || BASE.equals(h) ? certain(tails) : tails)
                                        .stream().map(t -> h + t)));
    }

    /** Each way to take one value from every list, in order: none when a list is empty. */
    public static List<List<String>> ways(List<List<String>> lists) {
        List<List<String>> out = List.of(List.of());
        for (List<String> next : lists) {
            out =
                    out.stream()
                            .flatMap(w ->
                                    next.stream()
                                            .map(v -> {
                                                List<String> more = new ArrayList<>(w);
                                                more.add(v);
                                                return more;
                                            }))
                            .limit(LIMIT)
                            .map(List::copyOf)
                            .toList();
        }
        return out;
    }

    /** The first expression inside a template substitution. */
    private static List<String> inner(WebNode node, Values scope, boolean open) {
        for (WebNode c : node.children()) {
            if (c.named()) {
                return fold(c, scope, open);
            }
        }
        return List.of();
    }

    /** What a chain of members, calls and fallbacks starts from ({@code a} in {@code a.b().c}). */
    public static WebNode root(WebNode node) {
        WebNode at = unwrap(node);
        WebNode next =
                switch (at.kind()) {
                    case "member_expression", "subscript_expression" -> at.child("object");
                    case "call_expression" -> at.child("function");
                    case "binary_expression" -> fallback(at) ? at.child("left") : null;
                    default -> null;
                };
        return next == null ? at : root(next);
    }

    private static boolean fallback(WebNode node) {
        WebNode op = node.child("operator");
        return op != null && ("??".equals(op.kind()) || "||".equals(op.kind()));
    }

    /**
     * The expression under parentheses, {@code as}, {@code satisfies} and {@code !}; the node
     * itself when it has none of them.
     */
    public static WebNode unwrap(WebNode node) {
        switch (node.kind()) {
            case "parenthesized_expression",
            "as_expression",
            "satisfies_expression",
            "non_null_expression":
                for (WebNode c : node.children()) {
                    if (c.named() && !"comment".equals(c.kind())) {
                        return unwrap(c);
                    }
                }
                return node;
            case "call_expression":
                WebNode frozen = frozen(node);
                return frozen == null ? node : unwrap(frozen);
            default:
                return node;
        }
    }

    /** The argument of {@code Object.freeze(x)}, or null when the node is not that call. */
    private static @Nullable WebNode frozen(WebNode node) {
        if (!"call_expression".equals(node.kind())) {
            return null;
        }
        WebNode callee = node.child("function");
        WebNode arguments = node.child("arguments");
        if (callee == null || arguments == null || !"Object.freeze".equals(chain(callee))) {
            return null;
        }
        List<WebNode> args =
                arguments.children().stream()
                        .filter(c -> c.named() && !"comment".equals(c.kind()))
                        .toList();
        return args.size() == 1 ? args.get(0) : null;
    }

    private static List<String> plus(WebNode node, Values scope, boolean open) {
        WebNode op = node.child("operator");
        WebNode left = node.child("left");
        WebNode right = node.child("right");
        if (op == null || !"+".equals(op.text()) || left == null || right == null) {
            return List.of();
        }
        List<String> l = fold(left, scope, open);
        return l.isEmpty() ? l : joined(l, fold(right, scope, open));
    }

    private static List<String> member(WebNode node, Values scope) {
        WebNode object = node.child("object");
        WebNode property = node.child("property");
        String holder = object == null ? null : chain(object);
        return holder == null || property == null || !named(object, property)
                ? List.of()
                : scope.members(holder, property.text());
    }

    private static List<String> subscript(WebNode node, Values scope, boolean open) {
        WebNode object = node.child("object");
        WebNode index = node.child("index");
        String key = index == null ? null : indexName(index);
        if (object == null || key == null) {
            return List.of();
        }
        String holder = chain(object);
        if (holder != null) {
            return scope.members(holder, key);
        }
        WebNode inner = unwrap(object);
        if (!"array".equals(inner.kind()) || !key.matches("\\d+")) {
            return List.of();
        }
        List<WebNode> items =
                inner.children().stream()
                        .filter(c -> c.named() && !"comment".equals(c.kind()))
                        .toList();
        int at = Integer.parseInt(key);
        return at < items.size() ? fold(items.get(at), scope, open) : List.of();
    }

    private static @Nullable String indexName(WebNode index) {
        if ("number".equals(index.kind()) && index.text() != null && index.text().matches("\\d+")) {
            return index.text();
        }
        return "string".equals(index.kind()) ? fold(index, Scope.NONE) : null;
    }

    /** The names of a chain {@code a.b.c} as written, or null when a part is no plain name. */
    private static @Nullable String chain(WebNode node) {
        if ("identifier".equals(node.kind()) || "this".equals(node.kind())) {
            return node.text();
        }
        WebNode object = node.child("object");
        WebNode property = node.child("property");
        if (!"member_expression".equals(node.kind())
                || object == null
                || property == null
                || !named(object, property)) {
            return null;
        }
        String holder = chain(object);
        return holder == null ? null : holder + "." + property.text();
    }

    /** Whether a member is named plainly; only {@code this} has private ones. */
    private static boolean named(WebNode object, WebNode property) {
        return "property_identifier".equals(property.kind())
                || "this".equals(object.kind())
                        && "private_property_identifier".equals(property.kind());
    }

    private static List<String> call(WebNode node, Values scope, boolean open) {
        WebNode callee = node.child("function");
        WebNode arguments = node.child("arguments");
        WebNode kept =
                callee == null || arguments == null
                        ? null
                        : keepsPlaceholder(callee, arguments, scope);
        if (kept != null) {
            return fold(kept, scope, open);
        }
        String name = callee == null ? null : calleeName(callee);
        if (name == null || arguments == null) {
            return List.of();
        }
        List<WebNode> given =
                arguments.children().stream()
                        .filter(a -> a.named() && !"comment".equals(a.kind()))
                        .toList();
        List<List<String>> ways =
                ways(
                        given.stream()
                                .map(a ->
                                        "spread_element".equals(a.kind())
                                                ? List.<String>of()
                                                : fold(a, scope, open))
                                .toList());
        return ways.size() == 1
                ? scope.calls(name, ways.get(0), given)
                : either(ways.stream().flatMap(w -> scope.calls(name, w, given).stream()).toList());
    }

    /**
     * The text of {@code path.replace("{name}", value)}: a path already written with its {@code
     * {name}} placeholder keeps it; the value is a runtime part. Null for any other call.
     */
    private static @Nullable WebNode keepsPlaceholder(
            WebNode callee, WebNode arguments, Values scope) {
        WebNode property = callee.child("property");
        WebNode object = callee.child("object");
        WebNode first =
                arguments.children().stream().filter(WebNode::named).findFirst().orElse(null);
        List<String> read = first == null ? List.of() : fold(first, scope, false);
        String token = read.size() == 1 ? read.get(0) : null;
        boolean placeholder =
                token != null
                        && token.length() > 2
                        && token.startsWith("{")
                        && token.endsWith("}")
                        && !token.contains(ANY);
        boolean replace =
                "member_expression".equals(callee.kind())
                        && property != null
                        && "replace".equals(property.text());
        return replace && placeholder ? object : null;
    }

    private static @Nullable String calleeName(WebNode callee) {
        return "this".equals(callee.kind()) ? null : chain(callee);
    }

    private static List<String> template(WebNode node, Values scope, boolean open) {
        List<String> out = List.of("");
        for (WebNode c : node.children()) {
            boolean value = "template_substitution".equals(c.kind());
            if (value || c.named()) {
                out = joined(out, value ? inner(c, scope, open) : one(text(List.of(c))));
            }
        }
        return out;
    }

    /** The characters of the fragments and escapes among {@code parts}. */
    private static @Nullable String text(List<WebNode> parts) {
        StringBuilder out = new StringBuilder();
        for (WebNode c : parts) {
            if ("string_fragment".equals(c.kind()) && c.text() != null) {
                out.append(c.text());
            } else if ("escape_sequence".equals(c.kind()) && c.text() != null) {
                String s = unescape(c.text());
                if (s == null) {
                    return null;
                }
                out.append(s);
            }
        }
        return out.toString();
    }

    private static @Nullable String unescape(String esc) {
        if (esc.length() == 2) {
            return switch (esc.charAt(1)) {
                case 'n' -> "\n";
                case 't' -> "\t";
                case 'r' -> "\r";
                case 'b' -> "\b";
                case 'f' -> "\f";
                case '\\', '\'', '"', '`', '$', '/' -> esc.substring(1);
                case '\n' -> "";
                default -> null;
            };
        }
        // regex: two-digit hex and four-digit unicode escapes only; braced and octal forms stay
        // unread
        if (esc.matches("\\\\u[0-9a-fA-F]{4}|\\\\x[0-9a-fA-F]{2}")) {
            return Character.toString(Integer.parseInt(esc.substring(2), 16));
        }
        return null;
    }
}
