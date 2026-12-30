package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.Fold;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Whether an interceptor's test passes only URLs that already state a host. */
final class HostCheck {

    private enum Query {
        TEST,
        MATCH,
        SEARCH
    }

    private final String file;
    private final Resolve resolve;
    private final Map<String, WebNode> patterns;
    private final Predicate<WebNode> requestUrl;

    HostCheck(
            String file,
            Resolve resolve,
            Map<String, WebNode> patterns,
            Predicate<WebNode> requestUrl) {
        this.file = file;
        this.resolve = resolve;
        this.patterns = patterns;
        this.requestUrl = requestUrl;
    }

    /** Whether the test holds only for a URL that starts with a scheme or with {@code //}. */
    boolean test(WebNode node) {
        WebNode at = Fold.unwrap(node);
        if ("binary_expression".equals(at.kind())) {
            WebNode op = at.child("operator");
            WebNode left = at.child("left");
            WebNode right = at.child("right");
            if (op == null || left == null || right == null) {
                return false;
            }
            String kind = op.text() == null ? "" : op.text();
            if ("||".equals(kind)) {
                return test(Fold.unwrap(left)) && test(Fold.unwrap(right));
            }
            return compare(Fold.unwrap(left), Fold.unwrap(right), kind)
                    || compare(Fold.unwrap(right), Fold.unwrap(left), flip(kind));
        }
        if (startsWith(at)) {
            return true;
        }
        Query query = query(at);
        return query == Query.TEST || query == Query.MATCH;
    }

    private boolean startsWith(WebNode test) {
        WebNode callee = test.child("function");
        WebNode args = test.child("arguments");
        if (callee == null || args == null || FileInfo.named(args).size() != 1) {
            return false;
        }
        String start = Fold.fold(FileInfo.named(args).get(0), Fold.Scope.NONE);
        return requestUrl.test(callee.child("object"))
                && "startsWith".equals(text(callee.child("property")))
                && start != null
                && start.startsWith("http");
    }

    private boolean compare(WebNode left, WebNode right, String op) {
        Query query = query(left);
        if (query == null) {
            return false;
        }
        return switch (query) {
            case SEARCH -> {
                Integer expected = integer(right);
                yield expected != null && holds(op, 0, expected) && !holds(op, -1, expected);
            }
            case MATCH -> isNull(right) && ("!==".equals(op) || "!=".equals(op));
            case TEST -> {
                Boolean expected = bool(right);
                yield expected != null
                        && holdsBool(op, true, expected)
                        && !holdsBool(op, false, expected);
            }
        };
    }

    private @Nullable Query query(WebNode node) {
        WebNode at = Fold.unwrap(node);
        if (!"call_expression".equals(at.kind())) {
            return null;
        }
        WebNode callee = at.child("function");
        WebNode args = at.child("arguments");
        if (callee == null || args == null || FileInfo.named(args).size() != 1) {
            return null;
        }
        WebNode property = callee.child("property");
        WebNode object = callee.child("object");
        WebNode arg = FileInfo.named(args).get(0);
        String name = text(property);
        if (object == null || name == null) {
            return null;
        }
        if ("test".equals(name)) {
            return hostPattern(pattern(object)) && requestUrl.test(arg) ? Query.TEST : null;
        }
        if ("match".equals(name) || "search".equals(name)) {
            return requestUrl.test(object) && hostPattern(pattern(arg))
                    ? ("match".equals(name) ? Query.MATCH : Query.SEARCH)
                    : null;
        }
        return null;
    }

    private @Nullable String pattern(WebNode expression) {
        WebNode at = Fold.unwrap(expression);
        for (int depth = 0; at != null && depth < 8; depth++) {
            if ("regex".equals(at.kind())) {
                WebNode body = at.child("pattern");
                String pattern = body == null ? null : body.text();
                return pattern == null ? null : pattern.replace("\\/", "/");
            }
            if (!"identifier".equals(at.kind()) || at.text() == null) {
                return null;
            }
            WebNode local = patterns.get(at.text());
            if (local != null) {
                at = Fold.unwrap(local);
                continue;
            }
            Resolve.Binding binding = resolve.bind(file, at.text());
            WebNode held = binding == null ? null : resolve.declared(binding);
            if (held == null) {
                return null;
            }
            at = Fold.unwrap(held);
        }
        return null;
    }

    private static boolean hostPattern(@Nullable String pattern) {
        if (pattern == null || !pattern.startsWith("^")) {
            return false;
        }
        return startsHost(pattern.substring(1), 0);
    }

    private static boolean startsHost(String p, int depth) {
        if (p.isEmpty() || depth > 8) {
            return false;
        }
        if (p.startsWith("//") || p.regionMatches(true, 0, "http", 0, 4)) {
            return true;
        }
        if (p.startsWith("(")) {
            return groupHost(p, depth);
        }
        if (p.startsWith("[") || p.startsWith("\\")) {
            return schemeHost(p);
        }
        int scheme = p.indexOf("://");
        return scheme > 0 && p.substring(0, scheme).matches("[A-Za-z][A-Za-z0-9+.-]*");
    }

    private static boolean groupHost(String p, int depth) {
        int close = closeParen(p, 0);
        if (close < 0) {
            return false;
        }
        String inner = p.substring(1, close);
        if (inner.startsWith("?:")) {
            inner = inner.substring(2);
        } else if (inner.startsWith("?")) {
            int colon = inner.indexOf(':');
            if (colon < 0) {
                return false;
            }
            inner = inner.substring(colon + 1);
        }
        int after = close + 1;
        String quantifier = "";
        if (after < p.length()) {
            char q = p.charAt(after);
            if (q == '?' || q == '*' || q == '+') {
                quantifier = String.valueOf(q);
                after++;
            } else if (q == '{') {
                int end = p.indexOf('}', after);
                if (end > after) {
                    quantifier = p.substring(after, end + 1);
                    after = end + 1;
                }
            }
        }
        String suffix = p.substring(after);
        boolean required = quantifier.isEmpty() || "+".equals(quantifier);
        if (required && suffix.startsWith("://")) {
            return true;
        }
        if (startsHost(suffix, depth + 1)) {
            return true;
        }
        if (!required) {
            return false;
        }
        for (String alt : alternatives(inner)) {
            if (!startsHost(alt, depth + 1)) {
                return false;
            }
        }
        return !inner.isEmpty();
    }

    private static boolean schemeHost(String p) {
        int scheme = p.indexOf("://");
        if (scheme <= 0) {
            return false;
        }
        String head = p.substring(0, scheme);
        if (head.contains("|")) {
            return false;
        }
        if (head.startsWith("[")) {
            int close = closingBracket(head, 0);
            if (close < 0) {
                return false;
            }
            return close + 1 >= head.length()
                    || head.charAt(close + 1) != '?' && head.charAt(close + 1) != '*';
        }
        if (head.startsWith("\\")) {
            int next = head.length() > 1 ? 2 : 1;
            if (next < head.length() && head.charAt(next) == '{') {
                int end = head.indexOf('}', next);
                if (end > next) {
                    next = end + 1;
                }
            }
            return next >= head.length() || head.charAt(next) != '?' && head.charAt(next) != '*';
        }
        return false;
    }

    private static int closeParen(String p, int at) {
        int depth = 0;
        boolean inClass = false;
        for (int i = at; i < p.length(); i++) {
            char c = p.charAt(i);
            if (c == '\\') {
                i++;
                continue;
            }
            if (inClass) {
                if (c == ']') {
                    inClass = false;
                }
                continue;
            }
            if (c == '[') {
                inClass = true;
            } else if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static int closingBracket(String p, int at) {
        for (int i = at + 1; i < p.length(); i++) {
            char c = p.charAt(i);
            if (c == '\\') {
                i++;
            } else if (c == ']') {
                return i;
            }
        }
        return -1;
    }

    private static List<String> alternatives(String inner) {
        List<String> out = new ArrayList<>();
        int start = 0;
        int depth = 0;
        boolean inClass = false;
        for (int i = 0; i < inner.length(); i++) {
            char c = inner.charAt(i);
            if (c == '\\') {
                i++;
                continue;
            }
            if (inClass) {
                if (c == ']') {
                    inClass = false;
                }
                continue;
            }
            if (c == '[') {
                inClass = true;
            } else if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
            } else if (c == '|' && depth == 0) {
                out.add(inner.substring(start, i));
                start = i + 1;
            }
        }
        out.add(inner.substring(start));
        return out;
    }

    private static String flip(String op) {
        return switch (op) {
            case ">" -> "<";
            case ">=" -> "<=";
            case "<" -> ">";
            case "<=" -> ">=";
            default -> op;
        };
    }

    private static boolean holds(String op, int actual, int expected) {
        return switch (op) {
            case "===", "==" -> actual == expected;
            case "!==", "!=" -> actual != expected;
            case ">" -> actual > expected;
            case ">=" -> actual >= expected;
            case "<" -> actual < expected;
            case "<=" -> actual <= expected;
            default -> false;
        };
    }

    private static boolean holdsBool(String op, boolean actual, boolean expected) {
        return switch (op) {
            case "===", "==" -> actual == expected;
            case "!==", "!=" -> actual != expected;
            default -> false;
        };
    }

    private static @Nullable Boolean bool(WebNode node) {
        String kind = node.kind();
        if ("true".equals(kind) || "true".equals(node.text())) {
            return true;
        }
        return "false".equals(kind) || "false".equals(node.text()) ? false : null;
    }

    private static boolean isNull(WebNode node) {
        return "null".equals(node.kind()) || "null".equals(node.text());
    }

    private static @Nullable Integer integer(WebNode node) {
        WebNode at = Fold.unwrap(node);
        if ("number".equals(at.kind()) && at.text() != null) {
            try {
                return Integer.parseInt(at.text());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        if (!"unary_expression".equals(at.kind())) {
            return null;
        }
        boolean negative = at.children().stream().anyMatch(c -> "-".equals(c.text()));
        for (WebNode child : at.children()) {
            Integer value = integer(child);
            if (value != null) {
                return negative ? -value : value;
            }
        }
        return null;
    }

    private static @Nullable String text(@Nullable WebNode node) {
        return node == null ? null : node.text();
    }
}
