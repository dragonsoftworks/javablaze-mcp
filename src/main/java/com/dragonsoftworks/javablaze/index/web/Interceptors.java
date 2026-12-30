package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.index.Sources;
import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.Fold;
import com.dragonsoftworks.javablaze.rules.web.HttpRules;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the interceptors an angular app registers put before the URLs of its client: the prefixes of
 * the ones that send {@code req.clone({ url: prefix + req.url })} whatever it is given. One that
 * may do something else, or whose prefix cannot be read, leaves every URL as the code states it.
 */
final class Interceptors {

    private static final String NOTHING = "";

    private final Syntax syntax;
    private final Resolve resolve;
    private final Requests requests;
    private final Set<String> registering = ConcurrentHashMap.newKeySet();
    private final Set<String> bypassing = ConcurrentHashMap.newKeySet();
    private final Set<String> apps = ConcurrentHashMap.newKeySet();
    private final Map<String, List<String>> prefixes = new ConcurrentHashMap<>();

    Interceptors(Syntax syntax, Resolve resolve, Requests requests) {
        this.syntax = Objects.requireNonNull(syntax);
        this.resolve = Objects.requireNonNull(resolve);
        this.requests = Objects.requireNonNull(requests);
    }

    /** Takes note of a file that starts an app or registers interceptors. */
    void prepare(String file, String text) {
        if (Sources.readsAsTestPath(file)) {
            return;
        }
        if (HttpRules.BOOTSTRAPS.stream().anyMatch(text::contains)) {
            apps.add(sourceRoot(file));
        }
        if (text.contains(HttpRules.WITH_INTERCEPTORS)
                || text.contains(HttpRules.HTTP_INTERCEPTORS)) {
            registering.add(file);
        }
        if (text.contains(HttpRules.HTTP_BACKEND)) {
            bypassing.add(file);
        }
    }

    /** What the angular client puts before a URL sent in a file, "" when nothing is known. */
    List<String> prefix(String file) {
        if (registering.isEmpty() || bypassing.contains(file)) {
            return List.of(NOTHING);
        }
        String app = app(file);
        if (app == null) {
            return List.of(NOTHING);
        }
        List<String> known = prefixes.get(app);
        if (known == null) {
            known = read(app);
            prefixes.put(app, known);
        }
        return known;
    }

    /** The folder an app stands in: the one that holds the {@code src} of its file. */
    private static String sourceRoot(String file) {
        String dir = "/" + RepoFiles.dir(file) + "/";
        int src = dir.lastIndexOf("/src/");
        return src < 0 ? RepoFiles.dir(file) : src == 0 ? "" : dir.substring(1, src);
    }

    /** The app a file belongs to: the only one, or the nearest around it; null when none is. */
    private @Nullable String app(String file) {
        if (apps.size() <= 1) {
            return "";
        }
        String nearest = null;
        for (String a : apps) {
            boolean in = a.isEmpty() || file.startsWith(a + "/");
            if (in && (nearest == null || a.length() > nearest.length())) {
                nearest = a;
            }
        }
        return nearest;
    }

    private List<String> read(String app) {
        Set<Resolve.Binding> registered = new HashSet<>();
        for (String file : registering) {
            if (app.equals(app(file)) && !registered(file, registered)) {
                return List.of(NOTHING);
            }
        }
        List<String> prefix = List.of(NOTHING);
        for (Resolve.Binding b : registered) {
            Prefixes put = put(b);
            // a second one that changes the URL: which comes first is not known
            if (!put.known() || changes(put.values()) && changes(prefix)) {
                return List.of(NOTHING);
            }
            if (changes(put.values())) {
                prefix = put.values();
            }
        }
        return prefix;
    }

    private static boolean changes(List<String> prefixes) {
        return prefixes.stream().anyMatch(p -> !p.isEmpty());
    }

    /** Adds the interceptors a file registers; false when one is not given by name. */
    private boolean registered(String file, Set<Resolve.Binding> out) {
        String text = Objects.requireNonNullElse(requests.text(file), "");
        for (Map<String, WebNode> row : syntax.query(file, text, HttpRules.interceptors())) {
            WebNode given = row.get("given");
            List<WebNode> names =
                    "arguments".equals(given.kind()) ? elements(file, given) : List.of(given);
            for (WebNode name : names) {
                if (!"identifier".equals(name.kind())) {
                    return false;
                }
                Resolve.Binding b = resolve.bind(file, name.text());
                if (b != null) {
                    out.add(b);
                }
            }
        }
        return true;
    }

    /** The elements of the array an argument list holds, or the arguments when it is no array. */
    private List<WebNode> elements(String file, WebNode arguments) {
        List<WebNode> args = FileInfo.named(arguments);
        if (args.size() == 1) {
            WebNode array = array(file, args.get(0));
            if (array != null) {
                return FileInfo.named(array);
            }
        }
        // a list held by a name that is not read stands for itself and is no interceptor
        return List.of(arguments);
    }

    private @Nullable WebNode array(String file, WebNode node) {
        WebNode value = "identifier".equals(node.kind()) ? held(file, node) : node;
        value = value == null ? null : Fold.unwrap(value);
        return value != null && "array".equals(value.kind()) ? value : null;
    }

    private @Nullable WebNode held(String file, WebNode name) {
        Resolve.Binding b = name.text() == null ? null : resolve.bind(file, name.text());
        return b == null ? null : resolve.declared(b);
    }

    /** The prefixes an interceptor puts, "" when it leaves the URL, unknown when not known. */
    private Prefixes put(Resolve.Binding b) {
        String text = Objects.requireNonNullElse(requests.text(b.file()), "");
        List<Map<String, WebNode>> found =
                syntax.query(b.file(), text, HttpRules.interceptorBodies()).stream()
                        .filter(r -> b.name().equals(r.get("name").text()))
                        .toList();
        if (found.size() != 1) {
            return Prefixes.unknown();
        }
        WebNode body = found.get(0).get("body");
        List<WebNode> rewrites = new ArrayList<>();
        rewrites(body, rewrites);
        if (rewrites.isEmpty()) {
            return Prefixes.of(List.of(NOTHING));
        }
        List<String> params = FileInfo.paramNames(found.get(0).get("params"));
        if (params.size() < 2) {
            return Prefixes.unknown();
        }
        return new Body(b.file(), params.get(0), params.get(1)).analyze(body);
    }

    /** The nodes that may make a request with another URL. */
    private static void rewrites(WebNode node, List<WebNode> out) {
        if ("new_expression".equals(node.kind())
                && isName(node.child("constructor"), HttpRules.HTTP_REQUEST)) {
            out.add(node);
        }
        WebNode config = cloned(node, null);
        if (config != null
                && (!"object".equals(config.kind())
                        || Requests.stated(config, "url") != null
                        || config.children().stream()
                                .anyMatch(c -> "spread_element".equals(c.kind())))) {
            out.add(node);
        }
        node.children().forEach(c -> rewrites(c, out));
    }

    /** What {@code req.clone(...)} is given, for a request of that name or any; else null. */
    private static @Nullable WebNode cloned(WebNode node, @Nullable String request) {
        WebNode callee = "call_expression".equals(node.kind()) ? node.child("function") : null;
        WebNode args = node.child("arguments");
        if (callee == null || args == null || !isName(callee.child("property"), "clone")) {
            return null;
        }
        boolean same = request == null || isName(callee.child("object"), request);
        return same ? FileInfo.named(args).stream().findFirst().orElse(null) : null;
    }

    private static boolean isName(@Nullable WebNode node, String name) {
        return node != null && name.equals(node.text());
    }

    /** The body of an interceptor by the names of its parameters, and its values. */
    private final class Body {

        private final String file;
        private final String next;
        private final Map<String, Alias> requests = new HashMap<>();
        private final Map<String, WebNode> urls = new HashMap<>();
        private final Set<Integer> expanding = new HashSet<>();

        Body(String file, String request, String next) {
            this.file = file;
            this.next = next;
            requests.put(request, new Alias(null));
        }

        /** What an interceptor sends, as its prefixes, or unknown when that cannot be told. */
        Prefixes analyze(WebNode body) {
            Flow flow =
                    "statement_block".equals(body.kind())
                            ? sequence(FileInfo.named(body))
                            : new Flow(List.of(sent(body)), false);
            List<Result> results = new ArrayList<>(flow.done());
            if (flow.falls()) {
                results.add(Result.fail());
            }
            return prefixes(results);
        }

        private Prefixes prefixes(List<Result> results) {
            if (results.isEmpty()) {
                return Prefixes.unknown();
            }
            List<String> out = new ArrayList<>();
            for (Result result : results) {
                if (result.unknown() || result.leaves()) {
                    return Prefixes.unknown();
                }
                Prefixes found = prefixesOf(result.url());
                if (!found.known() || !addAll(out, found.values())) {
                    return Prefixes.unknown();
                }
            }
            return out.isEmpty() ? Prefixes.unknown() : Prefixes.of(out);
        }

        private static boolean addAll(List<String> out, List<String> values) {
            for (String p : values) {
                if (p.isEmpty()) {
                    return false;
                }
                if (!out.contains(p)) {
                    out.add(p);
                }
            }
            return true;
        }

        /** A request expression: a clone of the request with the URL it states, if any. */
        private @Nullable Alias requestAlias(WebNode node) {
            WebNode at = Fold.unwrap(node);
            if ("identifier".equals(at.kind()) && at.text() != null) {
                return requests.get(at.text());
            }
            if (!"call_expression".equals(at.kind())) {
                return null;
            }
            WebNode callee = at.child("function");
            WebNode args = at.child("arguments");
            String property =
                    Optional.ofNullable(callee)
                            .map(c -> c.child("property"))
                            .map(WebNode::text)
                            .orElse("");
            if (callee == null || args == null || !"clone".equals(property)) {
                return null;
            }
            WebNode object = callee.child("object");
            if (object == null || requestAlias(object) == null) {
                return null;
            }
            List<WebNode> given = FileInfo.named(args);
            if (given.isEmpty()) {
                return new Alias(null);
            }
            WebNode config = Fold.unwrap(given.get(0));
            if (!"object".equals(config.kind())
                    || config.children().stream()
                            .anyMatch(c -> "spread_element".equals(c.kind()))) {
                return null;
            }
            WebNode url = Requests.stated(config, "url");
            return new Alias(url == null ? null : Fold.unwrap(url));
        }

        private void declare(WebNode declarator) {
            if (!"variable_declarator".equals(declarator.kind())) {
                return;
            }
            WebNode name = declarator.child("name");
            WebNode value = declarator.child("value");
            if (name == null || value == null) {
                return;
            }
            Alias alias = requestAlias(value);
            if (alias != null) {
                if ("identifier".equals(name.kind()) && name.text() != null) {
                    requests.put(name.text(), alias);
                } else if ("object_pattern".equals(name.kind())) {
                    destructure(name, alias);
                }
                return;
            }
            if ("identifier".equals(name.kind()) && name.text() != null) {
                urlAlias(name.text(), value);
            }
        }

        private void urlAlias(String name, WebNode value) {
            WebNode at = Fold.unwrap(value);
            if ("identifier".equals(at.kind()) && at.text() != null) {
                if (urls.containsKey(at.text())) {
                    urls.put(name, urls.get(at.text()));
                }
                return;
            }
            if (!"member_expression".equals(at.kind())) {
                return;
            }
            WebNode property = at.child("property");
            WebNode object = at.child("object");
            if (property == null || object == null || !"url".equals(property.text())) {
                return;
            }
            Alias alias = requestAlias(object);
            if (alias != null) {
                urls.put(name, alias.url());
            }
        }

        private void destructure(WebNode pattern, Alias alias) {
            for (WebNode c : FileInfo.named(pattern)) {
                switch (c.kind()) {
                    case "shorthand_property_identifier_pattern" ->
                            destructured(c.text(), c.text(), alias);
                    case "object_assignment_pattern" -> {
                        String name = localPatternName(c.child("left")).orElse("");
                        destructured(name, name, alias);
                    }
                    case "pair_pattern" ->
                            destructured(
                                    Requests.keyOf(c.child("key")),
                                    localPatternName(c.child("value")).orElse(""),
                                    alias);
                    default -> {}
                }
            }
        }

        private void destructured(@Nullable String property, String name, Alias alias) {
            if (!name.isEmpty() && "url".equals(property)) {
                urls.put(name, alias.url());
            }
        }

        private Fold.Values scope(WebNode node) {
            return new BodyScope(this, Interceptors.this.requests.at(file, node, null));
        }

        private List<String> urlValue(@Nullable WebNode expression, Fold.Values scope) {
            if (expression == null) {
                return List.of(Fold.ANY);
            }
            if (!expanding.add(expression.start())) {
                return List.of();
            }
            try {
                return Fold.foldOpen(expression, scope);
            } finally {
                expanding.remove(expression.start());
            }
        }

        private Prefixes prefixesOf(WebNode url) {
            List<String> texts = Fold.foldOpen(url, scope(url));
            if (texts.isEmpty()) {
                return Prefixes.unknown();
            }
            List<String> out = new ArrayList<>();
            for (String text : texts) {
                if (!text.endsWith(Fold.ANY)) {
                    return Prefixes.unknown();
                }
                String head = text.substring(0, text.length() - Fold.ANY.length());
                if (head.contains(Fold.ANY) || head.contains(Fold.BASE)) {
                    return Prefixes.unknown();
                }
                String path = HttpRules.sameOrigin(head);
                if (path == null || !path.startsWith("/")) {
                    return Prefixes.unknown();
                }
                if (!out.contains(path)) {
                    out.add(path);
                }
            }
            return Prefixes.of(out);
        }

        private Flow sequence(List<WebNode> statements) {
            List<Result> done = new ArrayList<>();
            for (WebNode statement : statements) {
                Flow flow = statement(statement);
                done.addAll(flow.done());
                if (!flow.falls()) {
                    return new Flow(done, false);
                }
            }
            return new Flow(done, true);
        }

        private Flow statement(WebNode statement) {
            switch (statement.kind()) {
                case "statement_block":
                    return sequence(FileInfo.named(statement));
                case "lexical_declaration", "variable_declaration":
                    FileInfo.named(statement).forEach(this::declare);
                    return new Flow(List.of(), true);
                case "return_statement":
                    List<WebNode> value = FileInfo.named(statement);
                    return new Flow(
                            List.of(value.size() == 1 ? sent(value.get(0)) : Result.fail()), false);
                case "if_statement":
                    return flowIf(statement);
                case "else_clause":
                    return sequence(FileInfo.named(statement));
                default:
                    return new Flow(List.of(Result.fail()), false);
            }
        }

        private Flow flowIf(WebNode statement) {
            WebNode condition = statement.child("condition");
            WebNode consequence = statement.child("consequence");
            WebNode alternative = statement.child("alternative");
            if (condition != null && hostCheck(Fold.unwrap(condition))) {
                Flow host =
                        consequence == null
                                ? new Flow(List.of(Result.fail()), false)
                                : statement(consequence);
                boolean leaves =
                        !host.falls()
                                && !host.done().isEmpty()
                                && host.done().stream().allMatch(Result::leaves);
                if (!leaves) {
                    return new Flow(List.of(Result.fail()), false);
                }
                return alternative == null ? new Flow(List.of(), true) : statement(alternative);
            }
            Flow first = consequence == null ? new Flow(List.of(), true) : statement(consequence);
            Flow other = alternative == null ? new Flow(List.of(), true) : statement(alternative);
            List<Result> done = new ArrayList<>(first.done());
            done.addAll(other.done());
            return new Flow(done, first.falls() || other.falls());
        }

        private Result sent(WebNode value) {
            WebNode at = Fold.unwrap(value);
            if (!"call_expression".equals(at.kind())) {
                return Result.fail();
            }
            WebNode callee = at.child("function");
            WebNode args = at.child("arguments");
            if (callee == null || args == null) {
                return Result.fail();
            }
            WebNode object = callee.child("object");
            if (object != null && "call_expression".equals(object.kind())) {
                return sent(object);
            }
            boolean handled = isName(object, next) && isName(callee.child("property"), "handle");
            List<WebNode> given = FileInfo.named(args);
            if ((!handled && !isName(callee, next)) || given.size() != 1) {
                return Result.fail();
            }
            Alias alias = requestAlias(given.get(0));
            if (alias == null) {
                return Result.fail();
            }
            return alias.url() == null ? Result.leave() : Result.rewrite(alias.url());
        }

        /** Whether a test is {@code req.url.startsWith('http...')} or an {@code ||} of them. */
        private boolean hostCheck(WebNode test) {
            if ("binary_expression".equals(test.kind())) {
                WebNode op = test.child("operator");
                WebNode left = test.child("left");
                WebNode right = test.child("right");
                return op != null
                        && "||".equals(op.kind())
                        && left != null
                        && right != null
                        && hostCheck(Fold.unwrap(left))
                        && hostCheck(Fold.unwrap(right));
            }
            WebNode callee = test.child("function");
            WebNode args = test.child("arguments");
            if (callee == null || args == null || FileInfo.named(args).size() != 1) {
                return false;
            }
            String start = Fold.fold(FileInfo.named(args).get(0), Fold.Scope.NONE);
            return isRequestUrl(callee.child("object"))
                    && isName(callee.child("property"), "startsWith")
                    && start != null
                    && start.startsWith("http");
        }

        private boolean isRequestUrl(@Nullable WebNode node) {
            if (node == null) {
                return false;
            }
            WebNode at = Fold.unwrap(node);
            WebNode object = at.child("object");
            WebNode property = at.child("property");
            if (!"member_expression".equals(at.kind())
                    || property == null
                    || !"url".equals(property.text())
                    || object == null) {
                return false;
            }
            WebNode recv = Fold.unwrap(object);
            return "identifier".equals(recv.kind())
                    && recv.text() != null
                    && requests.containsKey(recv.text());
        }
    }

    /** The names in a body as {@link Fold.Values}, with the request's URL left as a marker. */
    private record BodyScope(Body body, Fold.Values base) implements Fold.Values {
        @Override
        public List<String> values(String name) {
            if (body.urls.containsKey(name)) {
                return body.urlValue(body.urls.get(name), this);
            }
            return base.values(name);
        }

        @Override
        public List<String> members(String object, String property) {
            if ("url".equals(property) && body.requests.containsKey(object)) {
                Alias alias = body.requests.get(object);
                return body.urlValue(alias.url(), this);
            }
            return base.members(object, property);
        }

        @Override
        public List<String> calls(String callee, List<String> args) {
            return base.calls(callee, args);
        }

        @Override
        public List<String> calls(String callee, List<String> args, List<WebNode> nodes) {
            return base.calls(callee, args, nodes);
        }

        @Override
        public String unread(WebNode part) {
            return base.unread(part);
        }
    }

    private static Optional<String> localPatternName(@Nullable WebNode value) {
        if (value == null) {
            return Optional.empty();
        }
        if ("assignment_pattern".equals(value.kind())) {
            return Optional.ofNullable(value.child("left")).map(WebNode::text);
        }
        return Optional.ofNullable(value.text());
    }

    /** An interceptor's prefixes; unknown when they cannot all be read. */
    private record Prefixes(boolean known, List<String> values) {
        static Prefixes unknown() {
            return new Prefixes(false, List.of());
        }

        static Prefixes of(List<String> values) {
            return new Prefixes(true, values);
        }
    }

    /** A request expression an interceptor holds under a name; {@code url} null when unchanged. */
    private record Alias(@Nullable WebNode url) {}

    /** What one path through an interceptor does with the request. */
    private record Result(boolean unknown, boolean leaves, @Nullable WebNode url) {
        static Result fail() {
            return new Result(true, false, null);
        }

        static Result leave() {
            return new Result(false, true, null);
        }

        static Result rewrite(WebNode url) {
            return new Result(false, false, url);
        }
    }

    private record Flow(List<Result> done, boolean falls) {}
}
