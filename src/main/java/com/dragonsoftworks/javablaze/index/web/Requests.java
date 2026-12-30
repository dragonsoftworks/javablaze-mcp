package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.Request;
import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.Fold;
import com.dragonsoftworks.javablaze.rules.web.HttpRules;

import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The requests a web file sends: {@code fetch}, axios and angular client calls with a path that
 * folds. A call whose verb or path cannot be read gives no row.
 */
final class Requests {

    /** Stands for a value that is not known but may be a base URL (an environment constant). */
    static final String BASE = Fold.BASE;

    /** What a name is as the value of a property: written out, or the shorthand. */
    private static final Set<String> NAMES = Set.of("identifier", "shorthand_property_identifier");

    private static final String UNDEFINED = "undefined";

    private final Syntax syntax;
    private final Resolve resolve;
    private final Path root;
    private final Map<String, FileInfo> infos = new ConcurrentHashMap<>();
    private final Wrappers wrappers;
    private final Classes classes;
    private final Clients clients;
    private final Tokens tokens;
    private final Nodes nodes;
    private final Interceptors interceptors;
    private final AtomicReference<Pattern> hint = new AtomicReference<>(HttpRules.hint(Set.of()));

    Requests(Syntax syntax, Resolve resolve, Path root) {
        this.syntax = Objects.requireNonNull(syntax);
        this.resolve = Objects.requireNonNull(resolve);
        this.root = Objects.requireNonNull(root);
        this.wrappers = new Wrappers(syntax, resolve, this);
        this.classes = new Classes(syntax, resolve, this);
        this.clients = new Clients(syntax, resolve, this);
        this.tokens = new Tokens(syntax, resolve, this);
        this.nodes = new Nodes(resolve, this);
        this.interceptors = new Interceptors(syntax, resolve, this);
    }

    /** Finds the axios instances and who extends what, before any request is read. */
    void prepare(List<String> files) {
        clients.prepare(files);
        files.parallelStream()
                .filter(f -> Syntax.langOf(f) != Syntax.Lang.HTML)
                .forEach(this::prepare);
        hint.set(HttpRules.hint(clients.instanceNames()));
    }

    private void prepare(String file) {
        String text = text(file);
        if (text == null) {
            return;
        }
        classes.prepare(file, text);
        tokens.prepare(file, text);
        interceptors.prepare(file, text);
        clients.prepare(file, text);
    }

    /** Whether a file is worth a parse for the requests it may send. */
    private boolean maySend(String file, String text) {
        return hint.get().matcher(text).find()
                || clients.imported(file, text)
                || classes.mayExtend(file) && HttpRules.INHERITED_CLIENT.matcher(text).find();
    }

    /** The requests one file sends. */
    List<Request> of(String file) {
        String text = text(file);
        Syntax.Lang lang = Syntax.langOf(file);
        if (text == null || lang == null || lang == Syntax.Lang.HTML) {
            return List.of();
        }
        Set<String> called = clients.called(file, text);
        if (called.isEmpty() && !maySend(file, text)) {
            return List.of();
        }
        FileInfo.Scan scan = FileInfo.read(syntax, file, text);
        infos.put(file, scan.info());
        List<Request> out = new ArrayList<>();
        List<Map<String, WebNode>> calls = new ArrayList<>(scan.calls());
        if (!called.isEmpty()) {
            syntax.query(file, text, HttpRules.instanceCalls()).stream()
                    .filter(c -> called.contains(c.get("fn").text()))
                    .forEach(calls::add);
        }
        Map<Integer, String> typed = calls.isEmpty() ? Map.of() : CallTypes.of(syntax, file, text);
        List<FileInfo.Generated> generated = scan.info().generated();
        for (Map<String, WebNode> call : calls) {
            if (!insideGenerated(generated, call)) {
                out.addAll(request(file, scan.info(), call, typed));
            }
        }
        for (FileInfo.Generated g : generated) {
            generated(file, scan.info(), g);
        }
        return out;
    }

    /** Whether a call stands in the body of a generated client method, a wrapper and no sender. */
    private static boolean insideGenerated(
            List<FileInfo.Generated> generated, Map<String, WebNode> call) {
        for (WebNode node : call.values()) {
            int at = node.start();
            for (FileInfo.Generated g : generated) {
                if (g.start() <= at && at < g.end()) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * A generated client method defines its path and verb but sends nothing there: the class method
     * of the same name is the wrapper, and its calls are the requests.
     */
    private void generated(String file, FileInfo info, FileInfo.Generated g) {
        String verb = HttpRules.method(Fold.fold(g.verb(), Fold.Scope.NONE));
        FileInfo.Fn method = info.classMethod(g.operation());
        boolean builder = false;
        if (method == null) {
            method = info.topFunction(g.operation());
            builder = method != null;
        }
        WebNode path = pathNode(file, info, g.path());
        if (method != null && verb != null) {
            for (String url : Fold.certain(Fold.foldOpen(path, at(file, path, null)))) {
                wrapper(
                        file,
                        method,
                        null,
                        new WrapperSink(
                                Clients.Base.NONE, tidy(url), verb, -1, null, builder, false, ""));
            }
        }
    }

    /** The path a builder names: a member resolved here or in the imported service. */
    private WebNode pathNode(String file, FileInfo info, WebNode path) {
        WebNode local = info.resolvedPath(path);
        if (local != path || !"member_expression".equals(path.kind())) {
            return local;
        }
        WebNode object = path.child("object");
        WebNode property = path.child("property");
        if (object == null || property == null || !"identifier".equals(object.kind())) {
            return path;
        }
        Resolve.Binding service = resolve.bind(file, object.text());
        return service == null ? path : info(service.file()).resolvedPath(path);
    }

    @Nullable String text(String file) {
        return RepoFiles.read(root, file);
    }

    /** What an imported file declares: read once, whether or not it sends requests itself. */
    FileInfo info(String file) {
        return infos.computeIfAbsent(
                file,
                f -> {
                    String text = text(f);
                    return FileInfo.read(syntax, text == null ? "" : f, text == null ? "" : text)
                            .info();
                });
    }

    /** The requests of one call: one for each class whose instances send another. */
    private List<Request> request(
            String file, FileInfo info, Map<String, WebNode> call, Map<Integer, String> typed) {
        WebNode fn = call.containsKey("fn") ? call.get("fn") : call.get("span_fn");
        WebNode word = call.get("verb");
        WebNode arg = given(call.get("url"));
        if (arg == null) {
            return List.of();
        }
        WebNode stated = call.get("rm");
        boolean config = "object".equals(arg.kind());
        FileInfo.Fn around = info.enclosing(fn.start());
        String verb =
                stated == null
                        ? verb(
                                word == null ? null : word.text(),
                                config ? arg : null,
                                call.get("opts"))
                        : HttpRules.method(statedVerb(file, stated, around));
        WebNode urlNode = config ? configUrl(arg) : arg;
        if (urlNode == null) {
            return List.of();
        }
        List<ClassFacts.@Nullable Type> running =
                classes.running(file, info.classAt(fn.start()), around);
        int line = (word == null ? fn : word).line();
        String function = info.functionAt(fn.start());
        String type = typed.get(fn.start());
        List<Classes.Sent> out = new ArrayList<>();
        for (ClassFacts.Type self : running) {
            List<String> bases = clients.of(file, call, self);
            for (String url : sent(file, around, self, call, urlNode, bases, verb)) {
                out.add(new Classes.Sent(self, new Request(verb, url, file, line, function, type)));
            }
        }
        return Classes.kept(running, out);
    }

    /**
     * The URL or config an argument gives: itself, or what a function returns, where a side that is
     * {@code undefined} sends nothing; null when that cannot be read.
     */
    private static @Nullable WebNode given(WebNode argument) {
        FileInfo.Function made = FileInfo.function(argument);
        if (made == null) {
            return argument;
        }
        WebNode at = made.body() == null ? null : Fold.unwrap(made.body());
        if (at == null || !"ternary_expression".equals(at.kind())) {
            return at;
        }
        WebNode one = Fold.unwrap(at.child("consequence"));
        WebNode other = Fold.unwrap(at.child("alternative"));
        return UNDEFINED.equals(other.text()) ? one : UNDEFINED.equals(one.text()) ? other : at;
    }

    /** The paths among these, each once: two that differ in their query are one request. */
    static List<String> paths(Stream<@Nullable String> urls) {
        Map<List<String>, String> out = new LinkedHashMap<>();
        urls.filter(Objects::nonNull).forEach(u -> out.putIfAbsent(Join.segments(u), u));
        return List.copyOf(out.values());
    }

    /** The paths a call sends itself; where it passes on a parameter, its function is a wrapper. */
    private List<String> sent(
            String file,
            FileInfo.@Nullable Fn around,
            ClassFacts.@Nullable Type self,
            Map<String, WebNode> call,
            WebNode urlNode,
            List<String> known,
            @Nullable String verb) {
        if (known.isEmpty()) {
            return List.of();
        }
        List<String> urls = new ArrayList<>();
        List<String> all = Fold.urls(Fold.foldOpen(urlNode, at(file, urlNode, around, self)));
        boolean choice = all.size() > 1;
        List<Clients.Base> bases = bases(file, call, known, all);
        if (verb != null && !call.containsKey("self")) {
            Factories.Factory factory =
                    Factories.around(
                            around,
                            info(file).functions(),
                            tidy(all),
                            f ->
                                    tidy(
                                            Fold.urls(
                                                    Fold.foldOpen(
                                                            urlNode, at(file, urlNode, f, self)))));
            if (factory != null) {
                bases.stream()
                        .flatMap(b -> factory.sinks(b, verb).stream())
                        .forEach(s -> wrapper(file, factory.fn(), self, s));
                all = all.stream().filter(u -> !Factories.open(u)).toList();
            }
        }
        for (String url : all) {
            String rel = tidy(url);
            // one side of a choice that says nothing of the path is no request
            boolean stated = !choice || !Slots.blank(rel);
            boolean through = call.containsKey("self");
            for (Clients.Base base : bases) {
                WrapperSink sink = new WrapperSink(base, rel, verb, -1, null, through, choice, "");
                if (!passedOn(file, around, self, call, sink) && verb != null && stated) {
                    urls.add(base.full(Slots.open(rel)));
                }
            }
        }
        return paths(urls.stream());
    }

    /**
     * What goes before the URLs of a call: the bases of its client, or what an interceptor puts.
     */
    private List<Clients.Base> bases(
            String file, Map<String, WebNode> call, List<String> known, List<String> urls) {
        List<String> prefixes = interceptors.prefix(file);
        return clients.isAngular(file, call) && prefixes.stream().anyMatch(p -> !p.isEmpty())
                ? prefixes.stream().map(p -> new Clients.Base(p, true).of(urls)).toList()
                : known.stream().map(b -> new Clients.Base(b, false)).toList();
    }

    /** Whether a call only passes on what its function is given: then that one is a wrapper. */
    private boolean passedOn(
            String file,
            FileInfo.@Nullable Fn around,
            ClassFacts.@Nullable Type self,
            Map<String, WebNode> call,
            WrapperSink sink) {
        if (sink.through()) {
            // a client method sends only when called: its callers are the requests
            wrapper(file, around, self, sink);
            return true;
        }
        int lead = Slots.leading(sink.template());
        int slot = lead >= 0 ? lead : Slots.glued(sink.template());
        if (slot < 0) {
            return false;
        }
        List<String> params = around == null ? List.of() : around.params();
        WebNode arg = given(call.get("url"));
        boolean config = arg != null && "object".equals(arg.kind());
        WebNode stated = call.get("rm");
        int opts =
                stated == null
                        ? verbParam(options(call, config), params, slot, sink.verb())
                        : Slots.leading(statedVerb(file, stated, around));
        wrapper(file, around, self, sink.with(opts, omittedVerb(around, opts)));
        return true;
    }

    /**
     * What the first argument of {@code request(verb, url)} holds: a method, the stand-in of the
     * parameter that gives it, or a text that is neither.
     */
    private String statedVerb(String file, WebNode stated, FileInfo.@Nullable Fn around) {
        List<String> all = Fold.foldOpen(stated, at(file, stated, around));
        return all.size() == 1 ? all.get(0) : "";
    }

    /** The default values a called wrapper's parameters state, in the file that declares it. */
    record Defaults(String file, Map<Integer, WebNode> values) {
        static final Defaults NONE = new Defaults("", Map.of());
    }

    /** The parameter defaults of the wrapper a call names, by position. */
    Defaults defaults(Resolve.Binding called) {
        String name = called.name();
        int dot = name.lastIndexOf('.');
        if (dot < 0) {
            FileInfo.Function fn = info(called.file()).function(name, -1);
            return fn == null || fn.defaults().isEmpty()
                    ? Defaults.NONE
                    : new Defaults(called.file(), fn.defaults());
        }
        Resolve.Binding owner = resolve.bind(called.file(), name.substring(0, dot));
        ClassFacts.Type type = classes.type(owner);
        if (type == null) {
            return Defaults.NONE;
        }
        Classes.Source source = classes.method(type, name.substring(dot + 1), false);
        if (source == null) {
            source = classes.method(type, name.substring(dot + 1), true);
        }
        return source == null || source.member().defaults().isEmpty()
                ? Defaults.NONE
                : new Defaults(source.owner().file(), source.member().defaults());
    }

    /** What the arguments of a call can be, with omitted ones taking their parameter default. */
    List<List<String>> callValues(
            String file,
            List<WebNode> args,
            FileInfo.@Nullable Fn around,
            ClassFacts.@Nullable Type self,
            Defaults defaults) {
        int count = args.size();
        for (int index : defaults.values().keySet()) {
            count = Math.max(count, index + 1);
        }
        List<List<String>> out = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            if (i < args.size()) {
                WebNode a = args.get(i);
                out.add(Fold.foldOpen(a, at(file, a, around, self)));
            } else {
                WebNode fallback = defaults.values().get(i);
                out.add(
                        fallback == null
                                ? List.of()
                                : Fold.foldOpen(fallback, at(defaults.file(), fallback, null)));
            }
        }
        return out;
    }

    /** The names visible where a node stands. */
    Fold.Values at(String file, WebNode node, FileInfo.@Nullable Fn around) {
        return at(file, node, around, null);
    }

    /** The same where the code runs in an instance of {@code self}. */
    Fold.Values at(
            String file,
            WebNode node,
            FileInfo.@Nullable Fn around,
            ClassFacts.@Nullable Type self) {
        return new PlaceScope(this, file, node.start(), around, self);
    }

    /** A function that sends its parameter as the URL: its calls are requests. */
    private void wrapper(
            String file,
            FileInfo.@Nullable Fn fn,
            ClassFacts.@Nullable Type self,
            WrapperSink sink) {
        boolean readable = sink.verb() != null || sink.opts() >= 0;
        if (fn != null && readable) {
            wrappers.add(wrapperOf(file, fn, self), sink);
        }
    }

    /** What the callers of a function bind to: a method by the class it is called on. */
    Resolve.Binding wrapperOf(String file, FileInfo.Fn fn, ClassFacts.@Nullable Type self) {
        if (!fn.owner().isEmpty()) {
            return self == null ? new Resolve.Binding(file, fn.key()) : self.binding(fn.name());
        }
        String key = resolve.objectKey(file, fn.start());
        return new Resolve.Binding(file, key == null ? fn.key() : key);
    }

    /** What states a call's options: its config object, or the argument after the URL. */
    private static @Nullable WebNode options(Map<String, WebNode> call, boolean config) {
        return config ? given(call.get("url")) : call.get("opts");
    }

    /**
     * Where a new wrapper's verb comes from: the parameter its options name the method from, else
     * the one after the URL.
     */
    private static int verbParam(
            @Nullable WebNode options, List<String> params, int url, @Nullable String verb) {
        int named = verb == null ? methodParam(options, params) : -1;
        return named >= 0 ? named : afterUrl(params, url, verb);
    }

    /** The parameter an options object takes its {@code method} from, or -1. */
    private static int methodParam(@Nullable WebNode options, List<String> params) {
        if (options == null || !"object".equals(options.kind())) {
            return -1;
        }
        WebNode method = stated(options, "method");
        boolean named = method != null && NAMES.contains(method.kind());
        return named ? params.indexOf(method.text()) : -1;
    }

    /**
     * Where a wrapper's verb comes from when its call does not state it: the parameter after the
     * URL.
     */
    static int afterUrl(List<String> params, int url, @Nullable String verb) {
        return verb == null && url + 1 < params.size() ? url + 1 : -1;
    }

    /**
     * The verb when a caller leaves out the options parameter at {@code opts}: the one its default
     * states, GET with no default; null when the default cannot be read or there is no parameter.
     */
    private static @Nullable String omittedVerb(FileInfo.@Nullable Fn fn, int opts) {
        return fn == null || opts < 0 ? null : verbOf(fn.defaults().get(opts));
    }

    /**
     * The same for a wrapper around the sink {@code inner}: a parameter with no default, passed
     * straight on, leaves the inner one out too.
     */
    static @Nullable String omittedVerb(
            WrapperSink inner, List<WebNode> args, FileInfo.Fn around, int opts) {
        boolean passed =
                opts >= 0
                        && !around.defaults().containsKey(opts)
                        && inner.opts() >= 0
                        && inner.opts() < args.size()
                        && around.params().get(opts).equals(args.get(inner.opts()).text());
        return passed ? inner.omitted() : omittedVerb(around, opts);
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

    /**
     * The URL of a request config: its {@code url}, or its {@code path} when it states a method.
     */
    private static @Nullable WebNode configUrl(WebNode config) {
        WebNode url = stated(config, "url");
        return url == null && stated(config, "method") != null ? stated(config, "path") : url;
    }

    /** What a request config gives for {@code key}: its value, or the shorthand {@code {key}}. */
    static @Nullable WebNode stated(WebNode config, String key) {
        WebNode value = pair(config, key);
        return value != null
                ? value
                : config.children().stream()
                        .filter(c -> "shorthand_property_identifier".equals(c.kind()))
                        .filter(c -> key.equals(c.text()))
                        .findFirst()
                        .orElse(null);
    }

    /** The value node of the property {@code key} of an object literal, or null. */
    static @Nullable WebNode pair(WebNode object, String key) {
        for (WebNode c : object.children()) {
            if ("pair".equals(c.kind()) && key.equals(keyOf(c.child("key")))) {
                return c.child("value");
            }
            if ("method_definition".equals(c.kind()) && key.equals(keyOf(c.child("name")))) {
                return c;
            }
            if ("shorthand_property_identifier".equals(c.kind()) && key.equals(c.text())) {
                return c;
            }
        }
        return null;
    }

    /** The name a key of an object literal states, or null when it is computed. */
    static @Nullable String keyOf(@Nullable WebNode key) {
        if (key == null) {
            return null;
        }
        return "property_identifier".equals(key.kind())
                ? key.text()
                : Fold.fold(key, Fold.Scope.NONE);
    }

    /**
     * The verb an options or config object states: none stated is GET, an unreadable one null. A
     * string is the method itself, given for a parameter that names it.
     */
    static @Nullable String verbOf(@Nullable WebNode options) {
        if (options == null) {
            return "GET";
        }
        if ("call_expression".equals(options.kind())) {
            return statedByCall(options);
        }
        if ("string".equals(options.kind())) {
            return HttpRules.method(Fold.fold(options, Fold.Scope.NONE));
        }
        if (!"object".equals(options.kind())) {
            return null;
        }
        WebNode method = pair(options, "method");
        if (method == null) {
            // a spread or a shorthand {method} takes the verb from elsewhere (a caller's options)
            boolean elsewhere =
                    options.children().stream()
                            .anyMatch(c ->
                                    "spread_element".equals(c.kind())
                                            || "shorthand_property_identifier".equals(c.kind())
                                                    && "method".equals(c.text()));
            return elsewhere ? null : "GET";
        }
        return HttpRules.method(Fold.fold(method, Fold.Scope.NONE));
    }

    /** The verb a call that builds the options states as its first argument ({@code f('POST')}). */
    private static @Nullable String statedByCall(WebNode call) {
        WebNode args = call.child("arguments");
        WebNode first =
                args == null
                        ? null
                        : args.children().stream().filter(WebNode::named).findFirst().orElse(null);
        return first == null ? null : HttpRules.method(Fold.fold(first, Fold.Scope.NONE));
    }

    static List<String> tidy(List<String> folded) {
        return folded.stream().map(Requests::tidy).toList();
    }

    /** A folded string without its stand-ins: a leading base goes, any other becomes a wildcard. */
    static String tidy(String folded) {
        int i = 0;
        while (i < folded.length() && folded.startsWith(BASE, i)) {
            i += BASE.length();
        }
        String rel = folded.substring(i).replace(BASE, Fold.ANY);
        // a name right after a base: the base ends in the slash
        boolean named = i > 0 && !rel.isEmpty() && Character.isLetterOrDigit(rel.charAt(0));
        return named && !HttpRules.isAbsolute(rel) ? "/" + rel : rel;
    }

    /** The same-origin path of a base and a url, or null when it leaves the origin. */
    static @Nullable String full(String base, String folded) {
        String rel = tidy(folded);
        String joined = base.isEmpty() || HttpRules.isAbsolute(rel) ? rel : join(base, rel);
        String path = HttpRules.sameOrigin(joined);
        return path != null && path.startsWith("/") ? path : null;
    }

    private static String join(String base, String rel) {
        String head = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
        return head + (rel.startsWith("/") ? rel : "/" + rel);
    }

    /** A URL whose host is not known in full: its path behind a base. */
    static String withoutUnknownHost(String url) {
        int hostStart = HttpRules.isAbsolute(url) ? url.indexOf("//") + 2 : -1;
        int slash = hostStart < 0 ? -1 : url.indexOf('/', hostStart);
        String host =
                hostStart < 0 ? "" : url.substring(hostStart, slash < 0 ? url.length() : slash);
        boolean unknown = host.contains(Fold.ANY) || host.contains(BASE);
        return unknown ? BASE + (slash < 0 ? "" : url.substring(slash)) : url;
    }

    /** The name of the function around an offset, "" when none. */
    String functionAt(String file, int at) {
        return info(file).functionAt(at);
    }

    /** The text of the one function of that name in a file, or null. */
    @Nullable String source(String file, String name, String text) {
        return info(file).textOf(name, text);
    }

    Resolve resolve() {
        return resolve;
    }

    Classes classes() {
        return classes;
    }

    Clients clients() {
        return clients;
    }

    Tokens tokens() {
        return tokens;
    }

    Nodes nodes() {
        return nodes;
    }

    /** The wrappers found so far and what finds the rest. */
    Wrappers wrappers() {
        return wrappers;
    }
}
