package com.dragonsoftworks.javablaze.rules.web;

import com.dragonsoftworks.javablaze.model.web.WebNode;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Folds a web expression (string, {@code +}, template literal, constant name) to its string. Any
 * part it cannot read makes the whole result null: no partial path is ever reported.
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

    /** Where names come from: the constants of a file, its imports included. */
    public interface Scope {
        /** Nothing is known. */
        Scope NONE = new Nothing();

        /** The string a constant name holds, or null. */
        @Nullable String value(String name);

        /**
         * The string held by {@code object.property} (a namespace import, a barrel, a class, {@code
         * this}, or a chain of names {@code a.b}), or null.
         */
        @Nullable String member(String object, String property);

        /**
         * The string a call of {@code callee} ({@code f}, {@code object.f} or {@code this.f}) gives
         * for these arguments, or null.
         */
        default @Nullable String call(String callee, List<String> args) {
            return null;
        }

        /** What an open fold puts for a part it cannot read. */
        default String unread(WebNode part) {
            return ANY;
        }
    }

    private Fold() {}

    /** What an unknown part of a path stands for in {@link #foldOpen}: any one segment text. */
    public static final String ANY = "{}";

    /** The string the node stands for, or null when any part is unknown. */
    public static @Nullable String fold(WebNode node, Scope scope) {
        return fold(node, scope, false);
    }

    /**
     * As {@link #fold}, but a part that is not known becomes {@link #ANY}, or what the scope puts
     * for it: for URLs, where the literal parts still tell the path. Null only for a fragment that
     * cannot be read.
     */
    public static @Nullable String foldOpen(WebNode node, Scope scope) {
        return fold(node, scope, true);
    }

    private static @Nullable String fold(WebNode node, Scope scope, boolean open) {
        String known = known(node, scope, open);
        return known == null && open && !"string".equals(node.kind()) ? scope.unread(node) : known;
    }

    private static @Nullable String known(WebNode node, Scope scope, boolean open) {
        switch (node.kind()) {
            case "string":
                return text(node.children());
            case "template_string":
                return template(node, scope, open);
            case "binary_expression":
                return plus(node, scope, open);
            case "identifier":
                return node.text() == null ? null : scope.value(node.text());
            case "member_expression":
                return member(node, scope);
            case "call_expression":
                return call(node, scope, open);
            default:
                WebNode in = unwrap(node);
                return in == node ? null : fold(in, scope, open);
        }
    }

    /** The first expression inside a template substitution. */
    private static @Nullable String inner(WebNode node, Scope scope, boolean open) {
        for (WebNode c : node.children()) {
            if (c.named()) {
                return fold(c, scope, open);
            }
        }
        return null;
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
            default:
                return node;
        }
    }

    private static @Nullable String plus(WebNode node, Scope scope, boolean open) {
        WebNode op = node.child("operator");
        WebNode left = node.child("left");
        WebNode right = node.child("right");
        if (op == null || !"+".equals(op.text()) || left == null || right == null) {
            return null;
        }
        String l = fold(left, scope, open);
        String r = l == null ? null : fold(right, scope, open);
        return r == null ? null : l + r;
    }

    private static @Nullable String member(WebNode node, Scope scope) {
        WebNode object = node.child("object");
        WebNode property = node.child("property");
        String holder = object == null ? null : chain(object);
        return holder == null || property == null || !named(object, property)
                ? null
                : scope.member(holder, property.text());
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

    private static @Nullable String call(WebNode node, Scope scope, boolean open) {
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
            return null;
        }
        List<String> values = new ArrayList<>();
        for (WebNode a : arguments.children()) {
            if (!a.named() || "comment".equals(a.kind())) {
                continue;
            }
            String v = "spread_element".equals(a.kind()) ? null : fold(a, scope, open);
            if (v == null) {
                return null;
            }
            values.add(v);
        }
        return scope.call(name, values);
    }

    /**
     * The text of {@code path.replace("{name}", value)}: a path already written with its {@code
     * {name}} placeholder keeps it; the value is a runtime part. Null for any other call.
     */
    private static @Nullable WebNode keepsPlaceholder(
            WebNode callee, WebNode arguments, Scope scope) {
        WebNode property = callee.child("property");
        WebNode object = callee.child("object");
        WebNode first =
                arguments.children().stream().filter(WebNode::named).findFirst().orElse(null);
        String token = first == null ? null : fold(first, scope, false);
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

    private static @Nullable String template(WebNode node, Scope scope, boolean open) {
        StringBuilder out = new StringBuilder();
        for (WebNode c : node.children()) {
            if ("template_substitution".equals(c.kind())) {
                String part = inner(c, scope, open);
                if (part == null) {
                    return null;
                }
                out.append(part);
            } else if (c.named()) {
                String part = text(List.of(c));
                if (part == null) {
                    return null;
                }
                out.append(part);
            }
        }
        return out.toString();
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
