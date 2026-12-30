package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.Fold;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.stream.Collectors;

/**
 * Whether an interceptor's test passes only URLs that already state a host. The test is worked out
 * for a few URLs: it must fail for every path, and may pass for the start of a URL with a host.
 */
final class HostCheck {

    /** Only the starts of URLs, so a pattern may want more than they have. */
    private static final List<String> HOSTS = List.of("https://", "http://", "//");

    private static final List<String> PATHS =
            List.of("/", "/api/orders/1", "api/orders/1", "/assets/a.json", "assets/a.json", "./a");

    private static final int MAX_NAMES = 8;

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

    boolean test(WebNode condition) {
        return PATHS.stream().allMatch(url -> value(condition, url) == Truth.NO)
                && HOSTS.stream().anyMatch(url -> value(condition, url) != Truth.NO);
    }

    private enum Truth {
        YES,
        NO,
        UNKNOWN;

        static Truth of(boolean value) {
            return value ? YES : NO;
        }

        Truth not() {
            return this == UNKNOWN ? UNKNOWN : of(this == NO);
        }
    }

    private Truth value(@Nullable WebNode node, String url) {
        if (node == null) {
            return Truth.UNKNOWN;
        }
        WebNode at = Fold.unwrap(node);
        return switch (at.kind()) {
            case "call_expression" -> position(at) ? Truth.UNKNOWN : found(at, url);
            case "unary_expression" ->
                    "!".equals(text(at.child("operator")))
                            ? value(at.child("argument"), url).not()
                            : Truth.UNKNOWN;
            case "binary_expression" -> binary(at, url);
            default -> Truth.UNKNOWN;
        };
    }

    private Truth binary(WebNode at, String url) {
        WebNode left = at.child("left");
        WebNode right = at.child("right");
        String op = text(at.child("operator"));
        if (left == null || right == null || op == null) {
            return Truth.UNKNOWN;
        }
        if ("||".equals(op) || "&&".equals(op)) {
            Truth decides = Truth.of("||".equals(op));
            Truth first = value(left, url);
            Truth second = value(right, url);
            if (first == decides || second == decides) {
                return decides;
            }
            return first == second ? first : Truth.UNKNOWN;
        }
        return compared(Fold.unwrap(left), op + " " + source(right), url);
    }

    /** What a comparison of the search's result says about whether it found something. */
    private Truth compared(WebNode call, String comparison, String url) {
        return switch (comparison.replace("===", "==").replace("!==", "!=")) {
            case "== true", "!= false", "!= null", "== 0", "!= -1", "> -1", ">= 0" ->
                    found(call, url);
            case "== false", "!= true", "== null", "!= 0", "== -1", "< 0" -> found(call, url).not();
            default -> Truth.UNKNOWN;
        };
    }

    /** Whether a call answers with a position, where the first one counts as false. */
    private static boolean position(WebNode call) {
        WebNode callee = call.child("function");
        String name = callee == null ? null : text(callee.child("property"));
        return "search".equals(name) || "indexOf".equals(name);
    }

    /** Whether a call finds its pattern or text in the request's URL. */
    private Truth found(WebNode call, String url) {
        WebNode callee = call.child("function");
        WebNode args = call.child("arguments");
        if (callee == null || args == null || FileInfo.named(args).size() != 1) {
            return Truth.UNKNOWN;
        }
        WebNode object = callee.child("object");
        WebNode arg = FileInfo.named(args).get(0);
        String name = text(callee.child("property"));
        if (object == null || name == null) {
            return Truth.UNKNOWN;
        }
        if ("test".equals(name)) {
            return requestUrl.test(arg) ? found(regex(object), url) : Truth.UNKNOWN;
        }
        if (!requestUrl.test(object)) {
            return Truth.UNKNOWN;
        }
        return switch (name) {
            case "match", "search" -> found(regex(arg), url);
            case "startsWith" -> found(literal("^", arg), url);
            case "includes", "indexOf" -> found(literal("", arg), url);
            default -> Truth.UNKNOWN;
        };
    }

    private static Truth found(@Nullable Pattern pattern, String url) {
        if (pattern == null) {
            return Truth.UNKNOWN;
        }
        Matcher matcher = pattern.matcher(url);
        if (matcher.find()) {
            return Truth.YES;
        }
        boolean longer =
                HOSTS.contains(url) && pattern.pattern().startsWith("^") && matcher.hitEnd();
        return longer ? Truth.UNKNOWN : Truth.NO;
    }

    private static @Nullable Pattern literal(String anchor, WebNode arg) {
        String text = Fold.fold(arg, Fold.Scope.NONE);
        return text == null ? null : Pattern.compile(anchor + Pattern.quote(text));
    }

    /** The regex an expression is or names. */
    private @Nullable Pattern regex(WebNode expression) {
        WebNode at = Fold.unwrap(expression);
        for (int names = 0; "identifier".equals(at.kind()) && names < MAX_NAMES; names++) {
            WebNode held = patterns.get(at.text());
            if (held == null) {
                Resolve.Binding binding = resolve.bind(file, String.valueOf(at.text()));
                held = binding == null ? null : resolve.declared(binding);
            }
            if (held == null) {
                return null;
            }
            at = Fold.unwrap(held);
        }
        String pattern = "regex".equals(at.kind()) ? text(at.child("pattern")) : null;
        if (pattern == null) {
            return null;
        }
        String flags = text(at.child("flags"));
        boolean anyCase = flags != null && flags.contains("i");
        try {
            return Pattern.compile(pattern, anyCase ? Pattern.CASE_INSENSITIVE : 0);
        } catch (PatternSyntaxException e) {
            return null;
        }
    }

    private static String source(WebNode node) {
        return node.text() != null
                ? node.text()
                : node.children().stream().map(HostCheck::source).collect(Collectors.joining());
    }

    private static @Nullable String text(@Nullable WebNode node) {
        return node == null ? null : node.text();
    }
}
