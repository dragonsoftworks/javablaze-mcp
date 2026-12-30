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
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the interceptors an angular app registers put before the URLs of its client: the prefix of
 * the one that sends {@code req.clone({ url: prefix + req.url })} whatever it is given. One that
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
    private final Map<String, String> prefixes = new ConcurrentHashMap<>();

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
    String prefix(String file) {
        if (registering.isEmpty() || bypassing.contains(file)) {
            return NOTHING;
        }
        String app = app(file);
        if (app == null) {
            return NOTHING;
        }
        String known = prefixes.get(app);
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

    private String read(String app) {
        Set<Resolve.Binding> registered = new HashSet<>();
        for (String file : registering) {
            if (app.equals(app(file)) && !registered(file, registered)) {
                return NOTHING;
            }
        }
        String prefix = NOTHING;
        for (Resolve.Binding b : registered) {
            String put = put(b);
            // a second one that changes the URL: which comes first is not known
            if (put == null || !put.isEmpty() && !prefix.isEmpty()) {
                return NOTHING;
            }
            prefix = prefix + put;
        }
        return prefix;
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

    /** The prefix an interceptor puts, "" when it leaves the URL, null when that is not known. */
    private @Nullable String put(Resolve.Binding b) {
        String text = Objects.requireNonNullElse(requests.text(b.file()), "");
        List<Map<String, WebNode>> found =
                syntax.query(b.file(), text, HttpRules.interceptorBodies()).stream()
                        .filter(r -> b.name().equals(r.get("name").text()))
                        .toList();
        if (found.size() != 1) {
            return null;
        }
        WebNode body = found.get(0).get("body");
        List<WebNode> rewrites = new ArrayList<>();
        rewrites(body, rewrites);
        if (rewrites.isEmpty()) {
            return NOTHING;
        }
        List<String> params = FileInfo.paramNames(found.get(0).get("params"));
        if (rewrites.size() > 1 || params.size() < 2) {
            return null;
        }
        Body read = new Body(params.get(0), params.get(1), new HashMap<>());
        WebNode sent = read.sent(body);
        WebNode url = sent == null || !sent.equals(rewrites.get(0)) ? null : read.url(sent);
        return url == null ? null : prefix(b.file(), url);
    }

    /** What stands before {@code req.url} in a URL that ends with it, or null. */
    private @Nullable String prefix(String file, WebNode url) {
        List<String> texts = Fold.foldOpen(url, requests.at(file, url, null));
        String text = texts.size() == 1 ? texts.get(0) : NOTHING;
        if (!text.endsWith(Fold.ANY)) {
            return null;
        }
        String head = text.substring(0, text.length() - Fold.ANY.length());
        String path =
                head.contains(Fold.ANY) || head.contains(Fold.BASE)
                        ? null
                        : HttpRules.sameOrigin(head);
        return path != null && path.startsWith("/") ? path : null;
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

    /** The body of an interceptor by the names of its parameters, and the constants in it. */
    private record Body(String request, String next, Map<String, WebNode> constants) {

        /** The clone every request without a host is sent on as, or null. */
        @Nullable WebNode sent(WebNode body) {
            if (!"statement_block".equals(body.kind())) {
                return passedOn(body);
            }
            for (WebNode s : FileInfo.named(body)) {
                if ("return_statement".equals(s.kind())) {
                    List<WebNode> value = FileInfo.named(s);
                    return value.size() == 1 ? passedOn(value.get(0)) : null;
                }
                if ("lexical_declaration".equals(s.kind())) {
                    FileInfo.named(s).forEach(this::declare);
                } else if (!skipsHosts(s)) {
                    return null;
                }
            }
            return null;
        }

        private void declare(WebNode declarator) {
            WebNode name = declarator.child("name");
            WebNode value = declarator.child("value");
            if (name != null && name.text() != null && value != null) {
                constants.put(name.text(), Fold.unwrap(value));
            }
        }

        private WebNode held(WebNode node) {
            WebNode at = Fold.unwrap(node);
            return at.text() == null ? at : constants.getOrDefault(at.text(), at);
        }

        /** What {@code next(x)} or {@code next.handle(x)} is given, whatever is called on it. */
        private @Nullable WebNode passedOn(WebNode value) {
            WebNode at = Fold.unwrap(value);
            WebNode callee = at.child("function");
            WebNode args = at.child("arguments");
            if (!"call_expression".equals(at.kind()) || callee == null || args == null) {
                return null;
            }
            WebNode object = callee.child("object");
            if (object != null && "call_expression".equals(object.kind())) {
                return passedOn(object);
            }
            boolean handled = isName(object, next) && isName(callee.child("property"), "handle");
            List<WebNode> given = FileInfo.named(args);
            return (handled || isName(callee, next)) && given.size() == 1
                    ? held(given.get(0))
                    : null;
        }

        /** The URL a clone of the request states when it ends with the one it had, or null. */
        @Nullable WebNode url(WebNode clone) {
            WebNode config = cloned(clone, request);
            WebNode stated = config == null ? null : Requests.stated(config, "url");
            if (stated == null) {
                return null;
            }
            WebNode url = held(stated);
            WebNode last = url.child("right");
            if ("template_string".equals(url.kind())) {
                List<WebNode> parts = FileInfo.named(url);
                WebNode end = parts.isEmpty() ? null : parts.get(parts.size() - 1);
                boolean filled = end != null && "template_substitution".equals(end.kind());
                last = filled ? FileInfo.named(end).stream().findFirst().orElse(null) : null;
            }
            return isUrl(last) ? url : null;
        }

        private boolean isUrl(@Nullable WebNode node) {
            return node != null
                    && isName(node.child("object"), request)
                    && isName(node.child("property"), "url");
        }

        /** Whether a statement is {@code if (req.url.startsWith('http')) ...}: hosts only. */
        private boolean skipsHosts(WebNode statement) {
            WebNode condition = statement.child("condition");
            if (!"if_statement".equals(statement.kind())
                    || condition == null
                    || statement.child("alternative") != null) {
                return false;
            }
            return hostCheck(Fold.unwrap(condition));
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
            return isUrl(callee.child("object"))
                    && isName(callee.child("property"), "startsWith")
                    && start != null
                    && start.startsWith("http");
        }
    }
}
