package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.Request;
import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.Fold;
import com.dragonsoftworks.javablaze.rules.web.HttpRules;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

/**
 * The requests a web file sends: {@code fetch}, axios and angular client calls with a path that
 * folds. A call whose verb or path cannot be read gives no row.
 */
final class Requests {

    /** Stands for a constant that is declared but not known (an environment base URL). */
    static final String BASE = "\u0004";

    private final Syntax syntax;
    private final Resolve resolve;
    private final Path root;
    private final Map<String, FileInfo> infos = new ConcurrentHashMap<>();
    private final Set<String> instanceFiles = ConcurrentHashMap.newKeySet();
    private final Set<String> instanceNames = ConcurrentHashMap.newKeySet();
    private final Wrappers wrappers;
    private final AtomicReference<Pattern> hint = new AtomicReference<>(HttpRules.hint(Set.of()));

    Requests(Syntax syntax, Resolve resolve, Path root) {
        this.syntax = Objects.requireNonNull(syntax);
        this.resolve = Objects.requireNonNull(resolve);
        this.root = Objects.requireNonNull(root);
        this.wrappers = new Wrappers(syntax, resolve, this);
    }

    /** Finds the files that declare an axios instance, before any request is read. */
    void prepare(List<String> files) {
        files.parallelStream()
                .filter(f -> Syntax.langOf(f) != Syntax.Lang.HTML)
                .filter(f ->
                        Optional.ofNullable(text(f)).orElse("").contains(HttpRules.INSTANCE_HINT))
                .filter(f -> info(f).hasAnyInstance())
                .forEach(f -> {
                    instanceFiles.add(f);
                    instanceNames.addAll(info(f).instanceNames());
                });
        hint.set(HttpRules.hint(instanceNames));
    }

    /** The requests one file sends. */
    List<Request> of(String file) {
        String text = text(file);
        Syntax.Lang lang = Syntax.langOf(file);
        if (text == null
                || lang == null
                || lang == Syntax.Lang.HTML
                || !hint.get().matcher(text).find()) {
            return List.of();
        }
        FileInfo.Scan scan = FileInfo.read(syntax, file, text);
        infos.put(file, scan.info());
        Runnable body = () -> scan.info().readBody(syntax, file, text);
        List<Request> out = new ArrayList<>();
        Map<Integer, String> typed =
                scan.calls().isEmpty() ? Map.of() : CallTypes.of(syntax, file, text);
        for (Map<String, WebNode> call : scan.calls()) {
            Request r = request(file, scan.info(), call, body, typed);
            if (r != null) {
                out.add(r);
            }
        }
        for (FileInfo.Generated g : scan.info().generated()) {
            generated(file, scan.info(), g);
        }
        return out;
    }

    /**
     * A generated client method defines its path and verb but sends nothing there: the class
     * method of the same name is the wrapper, and its calls are the requests.
     */
    private void generated(String file, FileInfo info, FileInfo.Generated g) {
        String folded = Fold.foldOpen(g.path(), new UrlScope(file));
        String verb = Fold.fold(g.verb(), Fold.Scope.NONE);
        String upper = verb == null ? null : verb.toUpperCase(Locale.ROOT);
        FileInfo.Fn method = info.classMethod(g.operation());
        if (folded != null && method != null && HttpRules.METHODS.contains(upper)) {
            wrapper(file, method, new Wrappers.Sink("", tidy(folded), upper, -1, false));
        }
    }

    @Nullable String text(String file) {
        try {
            return Files.readString(root.resolve(file));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** What an imported file declares: read once, whether or not it sends requests itself. */
    private FileInfo info(String file) {
        return infos.computeIfAbsent(
                file,
                f -> {
                    String text = text(f);
                    return FileInfo.read(syntax, text == null ? "" : f, text == null ? "" : text)
                            .info();
                });
    }

    private @Nullable Request request(
            String file,
            FileInfo info,
            Map<String, WebNode> call,
            Runnable body,
            Map<Integer, String> typed) {
        WebNode fn = call.containsKey("fn") ? call.get("fn") : call.get("span_fn");
        WebNode word = call.get("verb");
        WebNode arg = call.get("url");
        WebNode stated = call.get("rm");
        Receiver recv = word == null ? global(fn) : receiver(file, info, call);
        boolean config = "object".equals(arg.kind());
        String verb = verb(stated, word, config ? arg : null, call.get("opts"));
        WebNode urlNode = config ? configUrl(arg) : arg;
        if (recv == null || urlNode == null) {
            return null;
        }
        FileInfo.Fn around = info.enclosing(fn.start());
        List<String> params = around == null ? List.of() : around.params();
        Fold.Scope names = new UrlScope(file);
        String folded =
                Fold.foldOpen(
                        urlNode,
                        around == null
                                ? names
                                : new BodyScope(info, around, names, new HashSet<>(), body));
        if (folded == null) {
            return null;
        }
        String rel = tidy(folded);
        int lead = Slots.leading(rel);
        if (call.containsKey("self")) {
            // a client method sends only when called: its callers are the requests
            wrapper(file, around, new Wrappers.Sink(recv.base(), rel, verb, -1, true));
            return null;
        }
        if (lead >= 0) {
            wrapper(
                    file,
                    around,
                    new Wrappers.Sink(
                            recv.base(), rel, verb, afterUrl(params, lead, verb), false));
            return null;
        }
        String url = verb == null ? null : full(recv.base(), Slots.open(rel));
        if (url == null) {
            return null;
        }
        return new Request(
                verb,
                url,
                file,
                (word == null ? fn : word).line(),
                info.functionAt(fn.start()),
                typed.get(fn.start()));
    }

    /** A function that sends its parameter as the URL: its calls are requests. */
    private void wrapper(String file, FileInfo.@Nullable Fn fn, Wrappers.Sink sink) {
        boolean readable = sink.verb() != null || sink.opts() >= 0;
        if (fn != null && readable) {
            wrappers.add(new Resolve.Binding(file, fn.key()), sink);
        }
    }

    /**
     * Where a wrapper's verb comes from when its call does not state it: the parameter after the
     * URL.
     */
    static int afterUrl(List<String> params, int url, @Nullable String verb) {
        return verb == null && url + 1 < params.size() ? url + 1 : -1;
    }

    /** {@code fetch} and {@code axios} called by name. */
    private static @Nullable Receiver global(WebNode fn) {
        boolean named = HttpRules.FETCH.equals(fn.text()) || HttpRules.AXIOS.equals(fn.text());
        return named ? new Receiver("") : null;
    }

    /** The verb a call states: its method string ({@code request('GET', url)}), or as below. */
    private @Nullable String verb(
            @Nullable WebNode stated,
            @Nullable WebNode word,
            @Nullable WebNode config,
            @Nullable WebNode options) {
        return stated != null
                ? method(Fold.fold(stated, Fold.Scope.NONE))
                : verb(Optional.ofNullable(word).map(WebNode::text).orElse(null), config, options);
    }

    /**
     * The verb of a call: a verb method states it; fetch, axios and {@code request} read it from
     * the config object (the call's own, or its second argument); null when it cannot be read.
     */
    private @Nullable String verb(
            @Nullable String word, @Nullable WebNode config, @Nullable WebNode options) {
        if (word == null || HttpRules.REQUEST.equals(word)) {
            return word != null && config == null
                    ? null
                    : verbOf(config == null ? options : config);
        }
        return config == null ? HttpRules.VERBS.get(word) : null;
    }

    /** What a call's receiver is: an axios default or instance, or an angular client. */
    private record Receiver(String base) {}

    private @Nullable Receiver receiver(String file, FileInfo info, Map<String, WebNode> call) {
        if (call.containsKey("self")) {
            return new Receiver("");
        }
        WebNode field = call.get("field");
        if (field != null) {
            return info.isClient(field.text()) ? new Receiver("") : null;
        }
        String name = call.get("recv").text();
        if (HttpRules.AXIOS.equals(name) || info.isClient(name)) {
            return new Receiver("");
        }
        return instance(file, info, name);
    }

    /** An axios instance by name, here or imported; its base URL is the string it folds to. */
    private @Nullable Receiver instance(String file, FileInfo info, String name) {
        String where = file;
        String declared = name;
        FileInfo owner = info;
        if (!info.hasInstance(name)) {
            Resolve.Binding b = instanceFiles.isEmpty() ? null : resolve.bind(file, name);
            if (b == null
                    || !instanceFiles.contains(b.file())
                    || !info(b.file()).hasInstance(b.name())) {
                return null;
            }
            where = b.file();
            declared = b.name();
            owner = info(where);
        }
        WebNode config = owner.instanceConfig(declared);
        WebNode value = config == null ? null : pair(config, "baseURL");
        String folded = value == null ? "" : Fold.foldOpen(value, new UrlScope(where));
        String base = folded == null ? "" : tidy(folded);
        return new Receiver(base);
    }

    /** The URL of a request config: its {@code url}, or its {@code path} when it states a method. */
    private static @Nullable WebNode configUrl(WebNode config) {
        WebNode url = pair(config, "url");
        return url == null && pair(config, "method") != null ? pair(config, "path") : url;
    }

    /** The value node of the property {@code key} of an object literal, or null. */
    static @Nullable WebNode pair(WebNode object, String key) {
        for (WebNode c : object.children()) {
            if ("pair".equals(c.kind())) {
                WebNode k = c.child("key");
                String name = k == null ? null : Fold.fold(k, Fold.Scope.NONE);
                if (name == null && k != null && "property_identifier".equals(k.kind())) {
                    name = k.text();
                }
                if (key.equals(name)) {
                    return c.child("value");
                }
            }
        }
        return null;
    }

    /** The verb an options or config object states: none stated is GET, an unreadable one null. */
    static @Nullable String verbOf(@Nullable WebNode options) {
        if (options == null) {
            return "GET";
        }
        if ("call_expression".equals(options.kind())) {
            return statedByCall(options);
        }
        if (!"object".equals(options.kind())) {
            return null;
        }
        WebNode method = pair(options, "method");
        if (method == null) {
            // a spread or a shorthand {method} takes the verb from elsewhere (a caller's options)
            boolean elsewhere =
                    options.children().stream()
                            .anyMatch(
                                    c ->
                                            "spread_element".equals(c.kind())
                                                    || "shorthand_property_identifier".equals(c.kind())
                                                            && "method".equals(c.text()));
            return elsewhere ? null : "GET";
        }
        return method(Fold.fold(method, Fold.Scope.NONE));
    }

    /** The HTTP method a text names (any case), or null. */
    private static @Nullable String method(@Nullable String text) {
        String upper = text == null ? null : text.toUpperCase(Locale.ROOT);
        return upper != null && HttpRules.METHODS.contains(upper) ? upper : null;
    }

    /** The verb a call that builds the options states as its first argument ({@code f('POST')}). */
    private static @Nullable String statedByCall(WebNode call) {
        WebNode args = call.child("arguments");
        WebNode first =
                args == null
                        ? null
                        : args.children().stream().filter(WebNode::named).findFirst().orElse(null);
        return first == null ? null : method(Fold.fold(first, Fold.Scope.NONE));
    }

    /** A folded string without its stand-ins: a leading base goes, any other becomes a wildcard. */
    static String tidy(String folded) {
        int i = 0;
        while (i < folded.length() && folded.startsWith(BASE, i)) {
            i += BASE.length();
        }
        return folded.substring(i).replace(BASE, Fold.ANY);
    }

    /** The same-origin path of a base and a url, or null when it leaves the origin. */
    static @Nullable String full(String base, String folded) {
        String rel = tidy(folded);
        String joined = base.isEmpty() || isAbsolute(rel) ? rel : join(base, rel);
        String path = sameOrigin(joined);
        return path != null && path.startsWith("/") ? path : null;
    }

    private static boolean isAbsolute(String url) {
        return url.startsWith("http://") || url.startsWith("https://");
    }

    private static String join(String base, String rel) {
        String head = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
        return head + (rel.startsWith("/") ? rel : "/" + rel);
    }

    /** The path of an absolute URL on this machine, the string itself when not absolute. */
    private static @Nullable String sameOrigin(String url) {
        if (!isAbsolute(url)) {
            return url;
        }
        int hostStart = url.indexOf("//") + 2;
        int slash = url.indexOf('/', hostStart);
        String host = slash < 0 ? url.substring(hostStart) : url.substring(hostStart, slash);
        int colon = host.indexOf(':');
        String name = colon < 0 ? host : host.substring(0, colon);
        return HttpRules.LOCAL_HOSTS.contains(name)
                ? (slash < 0 ? "/" : url.substring(slash))
                : null;
    }

    /** The name of the function around an offset, "" when none. */
    String functionAt(String file, int at) {
        return info(file).functionAt(at);
    }

    /** The text of the one function of that name in a file, or null. */
    @Nullable String source(String file, String name, String text) {
        return info(file).textOf(name, text);
    }

    /** The wrappers found so far and what finds the rest. */
    Wrappers wrappers() {
        return wrappers;
    }

    /** The names visible at the top of a file; a declared constant it cannot fold is a base. */
    Fold.Scope urlScope(String file) {
        return new UrlScope(file);
    }

    /**
     * The names inside one function: parameters as stand-ins, the one local that declares a name
     * (kept only when its later assignments add a query), and the fields of its class.
     */
    private record BodyScope(
            FileInfo info,
            FileInfo.Fn around,
            Fold.Scope names,
            Set<String> active,
            Runnable body)
            implements Fold.Scope {

        @Override
        public @Nullable String value(String name) {
            int at = around.params().indexOf(name);
            if (at >= 0) {
                return Slots.of(at);
            }
            body.run();
            List<WebNode> hits = info.declared(name, around);
            if (hits.isEmpty()) {
                return names.value(name);
            }
            if (hits.size() != 1 || !active.add("v:" + name)) {
                return null;
            }
            try {
                String base = Fold.foldOpen(hits.get(0), this);
                return base != null && addsQueryOnly(name, base) ? base : null;
            } finally {
                active.remove("v:" + name);
            }
        }

        /** Whether every later assignment to a name only appends a query to what it held. */
        private boolean addsQueryOnly(String name, String base) {
            for (FileInfo.Assign a : info.assigned(name, around)) {
                Fold.Scope seen = a.plus() ? this : new Held(name, base, this);
                String text = Fold.foldOpen(a.value(), seen);
                String tail = text == null ? null : a.plus() ? text : after(text, base);
                if (tail == null || !(tail.startsWith("?") || tail.startsWith("&"))) {
                    return false;
                }
            }
            return true;
        }

        private static @Nullable String after(String text, String base) {
            return text.startsWith(base) ? text.substring(base.length()) : null;
        }

        @Override
        public @Nullable String member(String object, String property) {
            if (!"this".equals(object)) {
                return names.member(object, property);
            }
            body.run();
            WebNode value = info.field(property, around.start());
            String key = "f:" + property;
            if (value == null || !active.add(key)) {
                return null;
            }
            try {
                return Fold.foldOpen(value, new BodyScope(info, around, names, active, body));
            } finally {
                active.remove(key);
            }
        }
    }

    /** A name that holds a known text, the rest as the scope has it. */
    private record Held(String name, String text, Fold.Scope rest) implements Fold.Scope {
        @Override
        public @Nullable String value(String n) {
            return name.equals(n) ? text : rest.value(n);
        }

        @Override
        public @Nullable String member(String object, String property) {
            return rest.member(object, property);
        }
    }

    private final class UrlScope implements Fold.Scope {
        private final String file;
        private final Fold.Scope constants;

        UrlScope(String file) {
            this.file = file;
            this.constants = resolve.scope(file);
        }

        @Override
        public @Nullable String value(String name) {
            String v = constants.value(name);
            return v != null || resolve.bind(file, name) == null ? v : BASE;
        }

        @Override
        public @Nullable String member(String object, String property) {
            String v = constants.member(object, property);
            if (v != null) {
                return v;
            }
            Resolve.Binding ns = resolve.bind(file, object);
            boolean known =
                    ns != null
                            && "*".equals(ns.name())
                            && resolve.export(ns.file(), property) != null;
            // an imported object whose property is not a constant (a runtime config value)
            boolean imported = ns != null && !"*".equals(ns.name()) && !"this".equals(object);
            return known || imported ? BASE : null;
        }
    }
}
