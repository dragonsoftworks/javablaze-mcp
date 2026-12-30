package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.Fold;
import com.dragonsoftworks.javablaze.rules.web.HttpRules;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * What the body of an interceptor sends for a request whose URL is a path. The body is walked in
 * its order, so a name holds what it was last given; a test of the URL takes the side a path takes,
 * and any other test takes both. {@link Fold#ANY} stands for the URL the request came with.
 */
final class InterceptorBody {

    private static final List<String> AS_IT_CAME = List.of(Fold.ANY);

    private final String next;
    private final Function<WebNode, Fold.Values> scopes;
    private final UrlTest urlTest;

    /** The URLs of the requests and the URLs held under a name, and what constants are set to. */
    private final Map<String, List<String>> requests = new HashMap<>();

    private final Map<String, List<String>> urls = new HashMap<>();
    private final Map<String, WebNode> constants = new HashMap<>();

    private final Set<String> sent = new LinkedHashSet<>();
    private boolean unknown;

    InterceptorBody(
            String file,
            Resolve resolve,
            Function<WebNode, Fold.Values> scopes,
            String request,
            String next) {
        this.next = Objects.requireNonNull(next);
        this.scopes = Objects.requireNonNull(scopes);
        this.urlTest = new UrlTest(file, resolve, constants, this::isUrl);
        requests.put(request, AS_IT_CAME);
    }

    /** What is put before a path, "" for nothing; empty when that cannot be told. */
    List<String> prefixes(WebNode body) {
        if (!"statement_block".equals(body.kind())) {
            send(body);
        } else if (sequence(FileInfo.named(body))) {
            unknown = true;
        }
        if (unknown || sent.isEmpty()) {
            return List.of();
        }
        if (sent.equals(Set.of(Fold.ANY))) {
            return List.of("");
        }
        List<String> out = new ArrayList<>();
        for (String text : sent) {
            String prefix = prefix(text);
            if (prefix == null) {
                return List.of();
            }
            out.add(prefix);
        }
        return out;
    }

    /** The path a URL puts before the one that came, or null when it does something else. */
    private static @Nullable String prefix(String text) {
        if (!text.endsWith(Fold.ANY)) {
            return null;
        }
        String head = text.substring(0, text.length() - Fold.ANY.length());
        if (head.contains(Fold.ANY) || head.contains(Fold.BASE)) {
            return null;
        }
        String path = HttpRules.sameOrigin(head);
        return path != null && path.startsWith("/") ? path : null;
    }

    // ---- statements

    /** Walks the statements; whether what follows them is reached. */
    private boolean sequence(List<WebNode> statements) {
        for (WebNode statement : statements) {
            if (!statement(statement)) {
                return false;
            }
        }
        return true;
    }

    private boolean statement(@Nullable WebNode statement) {
        if (statement == null) {
            return true;
        }
        switch (statement.kind()) {
            case "statement_block", "else_clause":
                return sequence(FileInfo.named(statement));
            case "lexical_declaration", "variable_declaration":
                FileInfo.named(statement).forEach(this::declare);
                return true;
            case "expression_statement":
                FileInfo.named(statement).forEach(this::assign);
                return true;
            case "comment", "empty_statement":
                return true;
            case "if_statement":
                return choice(statement);
            case "throw_statement":
                return false;
            case "return_statement":
                List<WebNode> value = FileInfo.named(statement);
                if (value.size() == 1) {
                    send(value.get(0));
                    return false;
                }
                break;
            default:
                break;
        }
        unknown = true;
        return false;
    }

    private boolean choice(WebNode statement) {
        WebNode first = statement.child("consequence");
        WebNode second = statement.child("alternative");
        UrlTest.Truth test = test(statement);
        if (test != UrlTest.Truth.UNKNOWN) {
            return statement(test == UrlTest.Truth.YES ? first : second);
        }
        Map<String, List<String>> requestsBefore = new HashMap<>(requests);
        Map<String, List<String>> urlsBefore = new HashMap<>(urls);
        boolean firstFalls = statement(first);
        Map<String, List<String>> requestsAfter = new HashMap<>(requests);
        Map<String, List<String>> urlsAfter = new HashMap<>(urls);
        replace(requests, requestsBefore);
        replace(urls, urlsBefore);
        boolean secondFalls = statement(second);
        if (firstFalls && secondFalls) {
            merge(requests, requestsAfter);
            merge(urls, urlsAfter);
        } else if (firstFalls) {
            replace(requests, requestsAfter);
            replace(urls, urlsAfter);
        }
        return firstFalls || secondFalls;
    }

    private static void replace(Map<String, List<String>> held, Map<String, List<String>> with) {
        held.clear();
        held.putAll(with);
    }

    /** A name holds what either side gave it, and is not known when one side did not tell. */
    private static void merge(Map<String, List<String>> held, Map<String, List<String>> other) {
        held.keySet().retainAll(other.keySet());
        held.replaceAll((name, texts) -> either(texts, other.get(name)));
    }

    private static List<String> either(List<String> one, List<String> other) {
        Set<String> all = new LinkedHashSet<>(one);
        all.addAll(other);
        return List.copyOf(all);
    }

    private UrlTest.Truth test(WebNode choice) {
        WebNode condition = choice.child("condition");
        return condition == null ? UrlTest.Truth.UNKNOWN : urlTest.onPaths(condition);
    }

    // ---- names

    private void declare(WebNode declarator) {
        WebNode name = declarator.child("name");
        WebNode value = declarator.child("value");
        if (name == null) {
            return;
        }
        if ("object_pattern".equals(name.kind())) {
            if (value != null) {
                FileFacts.bound(name, value).forEach(this::hold);
            }
        } else if (name.text() != null) {
            hold(name.text(), value);
            if (value != null) {
                constants.put(name.text(), value);
            }
        }
    }

    private void assign(WebNode expression) {
        WebNode left = expression.child("left");
        WebNode right = expression.child("right");
        if (left == null || left.text() == null) {
            return;
        }
        constants.remove(left.text());
        hold(left.text(), "assignment_expression".equals(expression.kind()) ? right : null);
    }

    private void hold(String name, @Nullable WebNode value) {
        List<String> request = value == null ? List.of() : request(value);
        List<String> url =
                value != null && request.isEmpty() && readsUrl(value) ? texts(value) : List.of();
        put(requests, name, request);
        put(urls, name, url);
    }

    private static void put(Map<String, List<String>> held, String name, List<String> texts) {
        if (texts.isEmpty()) {
            held.remove(name);
        } else {
            held.put(name, texts);
        }
    }

    private boolean readsUrl(WebNode node) {
        return isUrl(node) || node.children().stream().anyMatch(this::readsUrl);
    }

    /** Whether an expression is the URL of a request, or a name for one. */
    private boolean isUrl(@Nullable WebNode node) {
        if (node == null) {
            return false;
        }
        WebNode at = Fold.unwrap(node);
        if ("identifier".equals(at.kind()) || "shorthand_property_identifier".equals(at.kind())) {
            return urls.containsKey(at.text());
        }
        WebNode object = at.child("object");
        return object != null
                && "url".equals(text(at.child("property")))
                && requests.containsKey(Fold.unwrap(object).text());
    }

    // ---- requests

    /** Takes note of what an expression that is returned sends. */
    private void send(WebNode value) {
        WebNode at = Fold.unwrap(value);
        if ("ternary_expression".equals(at.kind())) {
            sides(at).forEach(this::send);
            return;
        }
        WebNode callee = at.child("function");
        WebNode args = at.child("arguments");
        if (callee == null || args == null) {
            unknown = true;
            return;
        }
        WebNode object = callee.child("object");
        if (object != null && "call_expression".equals(object.kind())) {
            send(object);
            return;
        }
        boolean handled =
                object != null
                        && next.equals(object.text())
                        && "handle".equals(text(callee.child("property")));
        List<WebNode> given = FileInfo.named(args);
        List<String> request =
                (handled || next.equals(callee.text())) && given.size() == 1
                        ? request(given.get(0))
                        : List.of();
        sent.addAll(request);
        unknown |= request.isEmpty();
    }

    /** The sides of a {@code ? :} that a path may take. */
    private List<WebNode> sides(WebNode choice) {
        WebNode first = Objects.requireNonNull(choice.child("consequence"));
        WebNode second = Objects.requireNonNull(choice.child("alternative"));
        return switch (test(choice)) {
            case YES -> List.of(first);
            case NO -> List.of(second);
            case UNKNOWN -> List.of(first, second);
        };
    }

    /** The URLs of the request an expression is; empty when it is none or not known. */
    private List<String> request(WebNode node) {
        WebNode at = Fold.unwrap(node);
        if ("identifier".equals(at.kind())) {
            return requests.getOrDefault(at.text(), List.of());
        }
        if ("ternary_expression".equals(at.kind())) {
            List<List<String>> sides = sides(at).stream().map(this::request).toList();
            return sides.stream().anyMatch(List::isEmpty)
                    ? List.of()
                    : sides.stream().reduce(InterceptorBody::either).orElse(List.of());
        }
        WebNode callee = at.child("function");
        WebNode args = at.child("arguments");
        WebNode object = callee == null ? null : callee.child("object");
        if (object == null || args == null || !"clone".equals(text(callee.child("property")))) {
            return List.of();
        }
        List<String> from = request(object);
        List<WebNode> given = FileInfo.named(args);
        if (from.isEmpty() || given.isEmpty()) {
            return from;
        }
        WebNode config = Fold.unwrap(given.get(0));
        if (!"object".equals(config.kind())
                || config.children().stream().anyMatch(c -> "spread_element".equals(c.kind()))) {
            return List.of();
        }
        WebNode url = Requests.stated(config, "url");
        return url == null ? from : texts(url);
    }

    // ---- values

    private List<String> texts(WebNode url) {
        return Fold.foldOpen(Fold.unwrap(taken(url)), new Scope(scopes.apply(url)));
    }

    /** The expression with each {@code ? :} that tests the URL replaced by the side taken. */
    private WebNode taken(WebNode node) {
        if ("ternary_expression".equals(node.kind())) {
            List<WebNode> sides = sides(node);
            if (sides.size() == 1) {
                return taken(sides.get(0));
            }
        }
        return new WebNode(
                node.kind(),
                node.field(),
                node.named(),
                node.error(),
                node.start(),
                node.end(),
                node.line(),
                node.text(),
                node.children().stream().map(this::taken).toList());
    }

    private static @Nullable String text(@Nullable WebNode node) {
        return node == null ? null : node.text();
    }

    /** The names in the body, with the URL of a request as it is held at that point. */
    private final class Scope implements Fold.Values {

        private final Fold.Values base;

        Scope(Fold.Values base) {
            this.base = base;
        }

        @Override
        public List<String> values(String name) {
            List<String> url = urls.get(name);
            return url == null ? base.values(name) : url;
        }

        @Override
        public List<String> members(WebNode object, String property) {
            List<String> url = "url".equals(property) ? requests.get(object.text()) : null;
            return url == null ? base.members(object, property) : url;
        }

        @Override
        public List<String> calls(WebNode callee, List<String> args, List<WebNode> nodes) {
            return base.calls(callee, args, nodes);
        }

        @Override
        public int length(WebNode array) {
            return base.length(array);
        }

        @Override
        public String unread(WebNode part) {
            return base.unread(part);
        }
    }
}
