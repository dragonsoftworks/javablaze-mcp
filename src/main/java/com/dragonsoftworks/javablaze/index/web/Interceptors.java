package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.index.Sources;
import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.Fold;
import com.dragonsoftworks.javablaze.rules.web.HttpRules;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
        List<String> put =
                new InterceptorBody(
                                b.file(),
                                resolve,
                                node -> requests.at(b.file(), node, null),
                                params.get(0),
                                params.get(1))
                        .prefixes(body);
        return put.isEmpty() ? Prefixes.unknown() : Prefixes.of(put);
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

    /** An interceptor's prefixes; unknown when they cannot all be read. */
    private record Prefixes(boolean known, List<String> values) {
        static Prefixes unknown() {
            return new Prefixes(false, List.of());
        }

        static Prefixes of(List<String> values) {
            return new Prefixes(true, values);
        }
    }
}
