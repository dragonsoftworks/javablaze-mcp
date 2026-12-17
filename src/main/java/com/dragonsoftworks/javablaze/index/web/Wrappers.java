package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.Request;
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
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Functions that pass a parameter on as the URL of a request (directly, or through other such
 * functions), and the requests their calls send. A call whose arguments do not fold gives no row.
 */
final class Wrappers {

    /** How many wrappers deep a request may sit behind the call that sends it. */
    private static final int DEPTH = 6;

    private static final Pattern IMPORT =
            // regex: finds an import statement before the parse; its length is bounded
            Pattern.compile("\\bimport\\b[^;]{0,2000}?\\bfrom\\s*['\"]");

    /**
     * A wrapper's request: the URL it sends with its parameters as slots, and where the verb is.
     */
    record Sink(String base, String template, @Nullable String verb, int opts) {}

    /** A verb read at a call: stated, or taken from the caller's own parameter {@code opts}. */
    private record Verb(@Nullable String fixed, int opts) {}

    private record Found(List<Request> rows, Map<Resolve.Binding, Set<Sink>> sinks) {
        static final Found NONE = new Found(List.of(), Map.of());
    }

    private record Local(String name, int at, WebNode value) {}

    private record Template(List<String> params, @Nullable WebNode body) {}

    private final Syntax syntax;
    private final Resolve resolve;
    private final Requests requests;
    private final Map<Resolve.Binding, Set<Sink>> sinks = new ConcurrentHashMap<>();

    Wrappers(Syntax syntax, Resolve resolve, Requests requests) {
        this.syntax = Objects.requireNonNull(syntax);
        this.resolve = Objects.requireNonNull(resolve);
        this.requests = Objects.requireNonNull(requests);
    }

    void add(Resolve.Binding wrapper, Sink sink) {
        sinks.computeIfAbsent(wrapper, k -> ConcurrentHashMap.newKeySet()).add(sink);
    }

    /** The requests sent by calls of the wrappers found while the files were read. */
    List<Request> rows(List<String> files) {
        Map<Resolve.Binding, Set<Sink>> start = new HashMap<>();
        sinks.forEach((b, s) -> start.put(b, Set.copyOf(s)));
        Map<Resolve.Binding, Set<Sink>> frontier = start;
        List<Request> out = new ArrayList<>();
        for (int depth = 1; depth <= DEPTH && !frontier.isEmpty(); depth++) {
            Pass pass = new Pass(frontier, depth < DEPTH);
            List<Found> found = files.parallelStream().map(pass::read).toList();
            Map<Resolve.Binding, Set<Sink>> next = new HashMap<>();
            for (Found f : found) {
                out.addAll(f.rows());
                f.sinks().forEach((b, all) -> keepNew(b, all, next));
            }
            frontier = next;
        }
        return out;
    }

    /** The sinks not seen before join the wrappers, and the next round. */
    private void keepNew(
            Resolve.Binding wrapper, Set<Sink> found, Map<Resolve.Binding, Set<Sink>> next) {
        for (Sink s : found) {
            if (sinks.computeIfAbsent(wrapper, k -> ConcurrentHashMap.newKeySet()).add(s)) {
                next.computeIfAbsent(wrapper, k -> new HashSet<>()).add(s);
            }
        }
    }

    /** One round: the calls of the wrappers found in the round before. */
    private final class Pass {
        private final Map<Resolve.Binding, Set<Sink>> frontier;
        private final boolean grow;
        private final Pattern called;
        private final Pattern declared;
        private final Pattern word;

        Pass(Map<Resolve.Binding, Set<Sink>> frontier, boolean grow) {
            this.frontier = frontier;
            this.grow = grow;
            String alternatives =
                    frontier.keySet().stream()
                            .map(Resolve.Binding::name)
                            .distinct()
                            .sorted()
                            .map(Pattern::quote)
                            .collect(Collectors.joining("|"));
            // regex: text tests before the parse, not code reading
            this.called = Pattern.compile("(?<![\\w$.])(" + alternatives + ")\\s*\\(");
            this.declared =
                    // regex: the same, for a declaration
                    Pattern.compile(
                            "\\b(?:function|const|let|var|class)\\s+(" + alternatives + ")\\b");
            // regex: the same, for a name inside an import
            this.word = Pattern.compile("\\b(" + alternatives + ")\\b");
        }

        private Set<String> matches(Pattern pattern, String text) {
            Set<String> out = new HashSet<>();
            Matcher m = pattern.matcher(text);
            while (m.find()) {
                out.add(m.group(1));
            }
            return out;
        }

        Found read(String file) {
            Syntax.Lang lang = Syntax.langOf(file);
            String text = lang == null || lang == Syntax.Lang.HTML ? null : requests.text(file);
            if (text == null) {
                return Found.NONE;
            }
            Set<String> mentioned = matches(declared, text);
            Matcher imports = IMPORT.matcher(text);
            while (imports.find()) {
                mentioned.addAll(matches(word, imports.group()));
            }
            mentioned.retainAll(matches(called, text));
            Map<String, Resolve.Binding> wanted = new TreeMap<>();
            for (String name : mentioned) {
                Resolve.Binding b = resolve.bind(file, name);
                if (b != null && frontier.containsKey(b)) {
                    wanted.put(name, b);
                }
            }
            return wanted.isEmpty() ? Found.NONE : new Site(file, text, wanted, this).read();
        }
    }

    /** The calls of wrappers in one file, with what folds their arguments. */
    private final class Site {
        private final String file;
        private final String text;
        private final Map<String, Resolve.Binding> wanted;
        private final Pass pass;
        private final List<FileInfo.Fn> fns = new ArrayList<>();
        private final List<Local> locals = new ArrayList<>();
        private final Map<String, WebNode> objects = new HashMap<>();
        private final Map<String, Template> templates = new HashMap<>();
        private final List<Request> rows = new ArrayList<>();
        private final Map<Resolve.Binding, Set<Sink>> grown = new HashMap<>();
        private final Fold.Scope top;

        Site(String file, String text, Map<String, Resolve.Binding> wanted, Pass pass) {
            this.file = file;
            this.text = text;
            this.wanted = wanted;
            this.pass = pass;
            this.top = requests.urlScope(file);
        }

        Found read() {
            List<Map<String, WebNode>> calls = new ArrayList<>();
            for (Map<String, WebNode> row :
                    syntax.query(file, text, HttpRules.wrapperCalls(wanted.keySet()))) {
                if (row.containsKey("args")) {
                    calls.add(row);
                } else if (row.containsKey("span_f")) {
                    fns.add(FileInfo.Fn.of(row));
                } else if (row.containsKey("ln")) {
                    WebNode name = row.get("ln");
                    locals.add(new Local(name.text(), name.start(), row.get("lv")));
                } else if (row.containsKey("on")) {
                    objects.merge(row.get("on").text(), row.get("ov"), (a, b) -> a);
                } else if (row.containsKey("tn")) {
                    templates.put(row.get("tn").text(), template(row.get("tp"), row.get("tb")));
                }
            }
            for (Map<String, WebNode> call : calls) {
                site(call);
            }
            return new Found(rows, grown);
        }

        private Template template(WebNode params, WebNode body) {
            return new Template(FileInfo.paramNames(params), returned(body));
        }

        private void site(Map<String, WebNode> call) {
            WebNode name = call.get("fn");
            Resolve.Binding wrapper = wanted.get(name.text());
            if (wrapper == null) {
                return;
            }
            List<WebNode> args = named(call.get("args"));
            FileInfo.Fn around = FileInfo.enclosing(fns, name.start());
            Names scope = new Names(around, Map.of(), new HashSet<>());
            List<@Nullable String> values = new ArrayList<>();
            for (WebNode a : args) {
                values.add(Fold.foldOpen(a, scope));
            }
            for (Sink s : pass.frontier.get(wrapper)) {
                send(s, args, values, around, name.line());
            }
        }

        private void send(
                Sink sink,
                List<WebNode> args,
                List<@Nullable String> values,
                FileInfo.@Nullable Fn around,
                int line) {
            String rel = Requests.tidy(Slots.fill(sink.template(), values));
            int lead = Slots.leading(rel);
            Verb verb = verb(sink, args, around, lead);
            if (lead >= 0) {
                boolean readable = verb.fixed() != null || verb.opts() >= 0;
                if (pass.grow && around != null && readable) {
                    grown.computeIfAbsent(
                                    new Resolve.Binding(file, around.name()), k -> new HashSet<>())
                            .add(new Sink(sink.base(), rel, verb.fixed(), verb.opts()));
                }
                return;
            }
            String path = verb.fixed() == null ? null : Requests.full(sink.base(), Slots.open(rel));
            if (path != null) {
                rows.add(
                        new Request(
                                verb.fixed(),
                                path,
                                file,
                                line,
                                Optional.ofNullable(around).map(FileInfo.Fn::name).orElse("")));
            }
        }

        /** The verb of a call: the wrapper's own, the one the options state, or the caller's. */
        private Verb verb(Sink sink, List<WebNode> args, FileInfo.@Nullable Fn around, int lead) {
            if (sink.verb() != null) {
                return new Verb(sink.verb(), -1);
            }
            if (sink.opts() >= args.size()) {
                return new Verb("GET", -1);
            }
            WebNode options = args.get(sink.opts());
            String stated = Requests.verbOf(options);
            if (stated != null || around == null) {
                return new Verb(stated, -1);
            }
            if ("call_expression".equals(options.kind())) {
                // a call that states no verb passes on only an options parameter it is given
                return new Verb(null, passedOptions(options, around, lead));
            }
            int own =
                    "identifier".equals(options.kind())
                            ? around.params().indexOf(options.text())
                            : -1;
            int next = lead < 0 ? -1 : Requests.afterUrl(around.params(), lead, null);
            return new Verb(null, own >= 0 ? own : next);
        }

        /** The one options parameter (by name) among a call's arguments, or -1. */
        private int passedOptions(WebNode call, FileInfo.Fn around, int lead) {
            WebNode args = call.child("arguments");
            List<Integer> found = new ArrayList<>();
            for (WebNode a : args == null ? List.<WebNode>of() : named(args)) {
                int at = "identifier".equals(a.kind()) ? around.params().indexOf(a.text()) : -1;
                if (at >= 0 && at != lead && HttpRules.OPTION_PARAMS.contains(a.text())) {
                    found.add(at);
                }
            }
            return found.size() == 1 ? found.get(0) : -1;
        }

        /** The names an argument may use: parameters as slots, locals, objects, small functions. */
        private final class Names implements Fold.Scope {
            private final FileInfo.@Nullable Fn around;
            private final Map<String, String> bound;
            private final Set<String> active;

            Names(FileInfo.@Nullable Fn around, Map<String, String> bound, Set<String> active) {
                this.around = around;
                this.bound = Objects.requireNonNull(bound);
                this.active = Objects.requireNonNull(active);
            }

            @Override
            public @Nullable String value(String name) {
                String given = bound.get(name);
                if (given != null) {
                    return given;
                }
                int slot = around == null ? -1 : around.params().indexOf(name);
                if (slot >= 0) {
                    return Slots.of(slot);
                }
                List<WebNode> hits = around == null ? List.of() : localsOf(name, around);
                if (hits.size() != 1) {
                    return hits.isEmpty() ? top.value(name) : null;
                }
                return active.add("v:" + name) ? foldLocal(name, hits.get(0)) : null;
            }

            private @Nullable String foldLocal(String name, WebNode value) {
                try {
                    return Fold.foldOpen(value, this);
                } finally {
                    active.remove("v:" + name);
                }
            }

            @Override
            public @Nullable String member(String object, String property) {
                WebNode value = property(objects.get(object), property);
                boolean text = value != null && !function(value);
                return text ? Fold.foldOpen(value, this) : top.member(object, property);
            }

            @Override
            public @Nullable String call(String callee, List<String> args) {
                Template t = templateOf(callee);
                if (t == null || t.body() == null || !active.add("c:" + callee)) {
                    return null;
                }
                try {
                    Map<String, String> given = new HashMap<>();
                    for (int i = 0; i < t.params().size(); i++) {
                        given.put(t.params().get(i), i < args.size() ? args.get(i) : Fold.ANY);
                    }
                    return Fold.foldOpen(t.body(), new Names(null, given, active));
                } finally {
                    active.remove("c:" + callee);
                }
            }
        }

        private List<WebNode> localsOf(String name, FileInfo.Fn around) {
            return locals.stream()
                    .filter(l -> l.name().equals(name))
                    .filter(l -> around.start() <= l.at() && l.at() < around.end())
                    .map(Local::value)
                    .toList();
        }

        private @Nullable Template templateOf(String callee) {
            int dot = callee.indexOf('.');
            if (dot < 0) {
                return templates.get(callee);
            }
            WebNode value =
                    property(objects.get(callee.substring(0, dot)), callee.substring(dot + 1));
            return value == null || !function(value)
                    ? null
                    : template(
                            Objects.requireNonNullElse(
                                    value.child("parameters"),
                                    Objects.requireNonNullElse(value.child("parameter"), value)),
                            value.child("body"));
        }
    }

    private static boolean function(WebNode value) {
        return "arrow_function".equals(value.kind()) || "function_expression".equals(value.kind());
    }

    private static @Nullable WebNode property(@Nullable WebNode object, String key) {
        return object == null ? null : Requests.pair(object, key);
    }

    /** The named arguments of an argument list, comments left out. */
    private static List<WebNode> named(WebNode arguments) {
        return arguments.children().stream()
                .filter(c -> c.named() && !"comment".equals(c.kind()))
                .toList();
    }

    /** The one expression a function body returns, or null when it does anything else. */
    private static @Nullable WebNode returned(@Nullable WebNode body) {
        if (body == null || !"statement_block".equals(body.kind())) {
            return body;
        }
        List<WebNode> statements = named(body);
        if (statements.size() != 1 || !"return_statement".equals(statements.get(0).kind())) {
            return null;
        }
        List<WebNode> value = named(statements.get(0));
        return value.size() == 1 ? value.get(0) : null;
    }
}
