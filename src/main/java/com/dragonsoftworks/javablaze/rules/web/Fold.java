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
         * {@code this}, or any expression that stands for an object).
         */
        List<String> members(WebNode object, String property);

        /**
         * The strings a call of {@code callee} ({@code f}, {@code object.f} or {@code this.f}) can
         * give for these arguments, folded from {@code nodes}.
         */
        List<String> calls(WebNode callee, List<String> args, List<WebNode> nodes);

        /** How many items the array an expression stands for has, or -1 when that is not known. */
        default int length(WebNode array) {
            return -1;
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
        default List<String> members(WebNode object, String property) {
            String names = chain(object);
            return names == null ? List.of() : one(member(names, property));
        }

        @Override
        default List<String> calls(WebNode callee, List<String> args, List<WebNode> nodes) {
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

    static List<String> fold(WebNode node, Values scope, boolean open) {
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
                return member(node, scope, open);
            case "subscript_expression":
                return subscript(node, scope, open);
            case "call_expression":
                return call(node, scope, open);
            case "new_expression":
                return UrlFold.values(node, scope, open);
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

    static List<String> limited(Stream<String> values) {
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

    private static List<String> member(WebNode node, Values scope, boolean open) {
        WebNode object = node.child("object");
        WebNode property = node.child("property");
        if (object != null && property != null) {
            List<String> urls = UrlFold.member(object, property.text(), scope, open);
            if (!urls.isEmpty()) {
                return urls;
            }
        }
        return object == null || property == null || !named(object, property)
                ? List.of()
                : scope.members(object, property.text());
    }

    private static List<String> subscript(WebNode node, Values scope, boolean open) {
        WebNode object = node.child("object");
        String key = key(node);
        if (object == null || key == null) {
            return List.of();
        }
        WebNode inner = unwrap(object);
        if (!"array".equals(inner.kind()) || !key.matches("\\d+")) {
            return scope.members(object, key);
        }
        List<WebNode> items =
                inner.children().stream()
                        .filter(c -> c.named() && !"comment".equals(c.kind()))
                        .toList();
        int at = Integer.parseInt(key);
        return at < items.size() ? fold(items.get(at), scope, open) : List.of();
    }

    /** The property a member or subscript reads, or null when it is not stated. */
    public static @Nullable String key(WebNode read) {
        WebNode property = read.child("property");
        WebNode index = read.child("index");
        return property != null ? property.text() : index == null ? null : indexName(index);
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
        return "subscript_expression".equals(node.kind())
                ? subscriptChain(node)
                : memberChain(node);
    }

    private static @Nullable String subscriptChain(WebNode node) {
        WebNode object = node.child("object");
        String key = key(node);
        String holder = object == null ? null : chain(object);
        return holder == null || key == null ? null : holder + "." + key;
    }

    private static @Nullable String memberChain(WebNode node) {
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
        if (callee != null && arguments != null) {
            List<String> literal = literalCall(callee, arguments, scope, open);
            if (!literal.isEmpty()) {
                return literal;
            }
        }
        if (callee == null || arguments == null || !names(callee)) {
            return List.of();
        }
        List<WebNode> given = arguments(arguments);
        List<List<String>> ways =
                ways(
                        given.stream()
                                .map(a ->
                                        "spread_element".equals(a.kind())
                                                ? List.<String>of()
                                                : fold(a, scope, open))
                                .toList());
        return ways.size() == 1
                ? scope.calls(callee, ways.get(0), given)
                : either(
                        ways.stream()
                                .flatMap(w -> scope.calls(callee, w, given).stream())
                                .toList());
    }

    private static List<WebNode> arguments(WebNode arguments) {
        return arguments.children().stream()
                .filter(a -> a.named() && !"comment".equals(a.kind()))
                .toList();
    }

    /**
     * A literal string or array method call ({@code join}, {@code concat}, {@code replace}, {@code
     * trim}).
     */
    private static List<String> literalCall(
            WebNode callee, WebNode arguments, Values scope, boolean open) {
        if (!"member_expression".equals(callee.kind())) {
            return List.of();
        }
        WebNode object = callee.child("object");
        WebNode property = callee.child("property");
        if (object == null || property == null) {
            return List.of();
        }
        String name = property.text();
        if ("toString".equals(name) && arguments(arguments).isEmpty()) {
            return UrlFold.values(object, scope, open);
        }
        return switch (name) {
            case "join" -> joinedLiteral(object, arguments, scope, open);
            case "concat" -> concatenated(object, arguments, scope, open);
            case "replace" -> replaced(object, arguments, scope, open);
            case "trim", "trimStart", "trimEnd" -> trimmed(name, object, arguments, scope, open);
            default -> List.of();
        };
    }

    private static List<String> joinedLiteral(
            WebNode object, WebNode arguments, Values scope, boolean open) {
        List<List<String>> parts = items(unwrap(object), scope, open);
        if (parts == null) {
            return List.of();
        }
        List<WebNode> args = arguments(arguments);
        List<String> separator = args.isEmpty() ? List.of(",") : fold(args.get(0), scope, false);
        if (separator.isEmpty()) {
            return List.of();
        }
        parts.add(separator);
        List<String> out = new ArrayList<>();
        for (List<String> way : ways(parts)) {
            String sep = way.get(way.size() - 1);
            out.add(String.join(sep, way.subList(0, way.size() - 1)));
        }
        return limited(out.stream());
    }

    /** What each item of an array can be, or null when one or their number is not known. */
    private static @Nullable List<List<String>> items(WebNode array, Values scope, boolean open) {
        boolean stated = "array".equals(array.kind());
        List<WebNode> nodes = stated ? arguments(array) : List.of();
        int length = stated ? nodes.size() : scope.length(array);
        List<List<String>> out = new ArrayList<>();
        for (int i = 0; i < length; i++) {
            List<String> values =
                    !stated
                            ? scope.members(array, Integer.toString(i))
                            : "spread_element".equals(nodes.get(i).kind())
                                    ? List.of()
                                    : fold(nodes.get(i), scope, open);
            if (values.isEmpty() && (stated || !open)) {
                return null;
            }
            out.add(values.isEmpty() ? List.of(scope.unread(array)) : values);
        }
        return length < 0 ? null : out;
    }

    private static List<String> concatenated(
            WebNode object, WebNode arguments, Values scope, boolean open) {
        List<String> head = fold(object, scope, false);
        if (head.isEmpty()) {
            return List.of();
        }
        List<List<String>> parts = new ArrayList<>();
        parts.add(head);
        for (WebNode arg : arguments(arguments)) {
            if ("spread_element".equals(arg.kind())) {
                return List.of();
            }
            List<String> values = fold(arg, scope, open);
            if (values.isEmpty()) {
                return List.of();
            }
            parts.add(values);
        }
        List<String> out = new ArrayList<>();
        for (List<String> way : ways(parts)) {
            out.add(String.join("", way));
        }
        return limited(out.stream());
    }

    private static List<String> trimmed(
            String name, WebNode object, WebNode arguments, Values scope, boolean open) {
        if (!arguments(arguments).isEmpty()) {
            return List.of();
        }
        return limited(
                fold(object, scope, open).stream()
                        .map(t ->
                                switch (name) {
                                    case "trimStart" -> t.stripLeading();
                                    case "trimEnd" -> t.stripTrailing();
                                    default -> t.strip();
                                }));
    }

    private static List<String> replaced(
            WebNode object, WebNode arguments, Values scope, boolean open) {
        List<WebNode> args = arguments(arguments);
        if (args.size() < 2) {
            return List.of();
        }
        WebNode pattern = args.get(0);
        List<String> replacement = fold(args.get(1), scope, false);
        List<String> base = fold(object, scope, open);
        if (replacement.isEmpty() || base.isEmpty()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String baseText : base) {
            for (String with : replacement) {
                out.addAll(replace(baseText, pattern, with, scope));
            }
        }
        return limited(out.stream());
    }

    private static List<String> replace(String value, WebNode pattern, String with, Values scope) {
        return "regex".equals(pattern.kind())
                ? regexReplace(value, pattern, with)
                : literalReplace(value, pattern, with, scope);
    }

    private static List<String> regexReplace(String value, WebNode pattern, String with) {
        WebNode body = pattern.child("pattern");
        if (body == null || body.text() == null) {
            return List.of();
        }
        String regex = body.text().replace("\\/", "/");
        if ("/$".equals(regex)) {
            return List.of(
                    value.endsWith("/") ? value.substring(0, value.length() - 1) + with : value);
        }
        if ("^/".equals(regex)) {
            return List.of(value.startsWith("/") ? with + value.substring(1) : value);
        }
        return List.of();
    }

    private static List<String> literalReplace(
            String value, WebNode pattern, String with, Values scope) {
        List<String> patterns = fold(pattern, scope, false);
        if (patterns.size() != 1 || patterns.get(0).isEmpty()) {
            return List.of();
        }
        String needle = patterns.get(0);
        int at = value.indexOf(needle);
        return List.of(
                at < 0
                        ? value
                        : value.substring(0, at) + with + value.substring(at + needle.length()));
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

    /** Whether a callee is a name or a property that is stated. */
    private static boolean names(WebNode callee) {
        return "identifier".equals(callee.kind())
                || callee.child("object") != null && key(callee) != null;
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
