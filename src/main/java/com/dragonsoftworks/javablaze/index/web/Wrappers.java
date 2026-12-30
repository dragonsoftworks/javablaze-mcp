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
import java.util.TreeSet;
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
            // regex: the names and the module of an import, before the parse; length bounded
            Pattern.compile("\\bimport\\b([\\s\\S]{0,4000}?)\\bfrom\\s*['\"]([^'\"\\n]*)['\"]");

    // regex: a name, and a name that may be called: followed by a bracket, ?. or a comment
    private static final String NAME = "[\\p{L}_$][\\p{L}\\p{N}_$]*";

    private static final Pattern WORD = Pattern.compile(NAME);
    private static final Pattern CALLED =
            Pattern.compile("(?<![\\p{L}\\p{N}_$])(" + NAME + ")\\s*[(<?/]");

    /**
     * A wrapper's request: the URL it sends with its parameters as slots, and where the verb is. A
     * {@code through} sink sends only when called: a method of its class that calls it becomes a
     * wrapper too and sends nothing itself. {@code omitted} is the verb of a call that leaves the
     * options parameter out, null when its default cannot be read.
     */
    record Sink(
            String base,
            String template,
            @Nullable String verb,
            int opts,
            @Nullable String omitted,
            boolean through) {}

    /** A verb read at a call: stated, or taken from the caller's own parameter {@code opts}. */
    private record Verb(@Nullable String fixed, int opts) {}

    private record Found(List<Request> rows, Map<Resolve.Binding, Set<Sink>> sinks) {
        static final Found NONE = new Found(List.of(), Map.of());
    }

    private record Local(String name, int at, WebNode value) {}

    private record Template(List<String> params, @Nullable WebNode body) {}

    /** A small function declared under a name at an offset. */
    private record Named(String name, int at, Template template) {}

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
        private final Set<String> plain;
        private final Set<String> methods;
        private final Pattern member;
        // one query text per round and kind: the compiled query is shared by every file
        private final String query;
        private final String queryWithMembers;

        Pass(Map<Resolve.Binding, Set<Sink>> frontier, boolean grow) {
            this.frontier = frontier;
            this.grow = grow;
            this.methods =
                    frontier.keySet().stream()
                            .map(Resolve.Binding::name)
                            .filter(n -> n.indexOf('.') > 0)
                            .map(n -> n.substring(n.indexOf('.') + 1))
                            .collect(Collectors.toCollection(TreeSet::new));
            this.plain = plainNames(frontier);
            this.query = HttpRules.wrapperCalls(plain, Set.of());
            this.queryWithMembers = HttpRules.wrapperCalls(plain, methods);
            // regex: text test before the parse for a call of a wrapper method on any receiver
            this.member = Pattern.compile("\\.\\s*(" + alternatives(methods) + ")\\s*[(<?/]");
        }

        /** The query for a file that calls these names: an import may rename a wrapper. */
        String query(boolean withMembers, Set<String> wanted) {
            if (plain.containsAll(wanted)) {
                return withMembers ? queryWithMembers : query;
            }
            Set<String> names = new TreeSet<>(plain);
            names.addAll(wanted);
            return HttpRules.wrapperCalls(names, withMembers ? methods : Set.of());
        }

        /** The names a file imports from a file of the project. */
        private Set<String> imported(String file, String text) {
            Set<String> out = new HashSet<>();
            Matcher m = IMPORT.matcher(text);
            while (m.find()) {
                if (resolve.module(file, m.group(2)) != null) {
                    out.addAll(matches(WORD, m.group(1), 0));
                }
            }
            return out;
        }

        private Set<String> matches(Pattern pattern, String text, int group) {
            Set<String> out = new HashSet<>();
            Matcher m = pattern.matcher(text);
            while (m.find()) {
                out.add(m.group(group));
            }
            return out;
        }

        Found read(String file) {
            Syntax.Lang lang = Syntax.langOf(file);
            String text = lang == null || lang == Syntax.Lang.HTML ? null : requests.text(file);
            if (text == null) {
                return Found.NONE;
            }
            boolean members = !methods.isEmpty() && member.matcher(text).find();
            // the text test only skips a file that has no call; the names are bound below
            Set<String> mentioned = imported(file, text);
            mentioned.addAll(plain);
            mentioned.retainAll(matches(CALLED, text, 1));
            Map<String, Resolve.Binding> wanted = new TreeMap<>();
            for (String name : mentioned) {
                Resolve.Binding b = resolve.bind(file, name);
                if (b != null && frontier.containsKey(b)) {
                    wanted.put(name, b);
                }
            }
            return wanted.isEmpty() && !members
                    ? Found.NONE
                    : new Site(file, text, wanted, this, members).read();
        }
    }

    private static Set<String> plainNames(Map<Resolve.Binding, Set<Sink>> frontier) {
        return frontier.keySet().stream()
                .map(Resolve.Binding::name)
                .filter(n -> n.indexOf('.') < 0)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static String alternatives(Set<String> names) {
        return names.stream().map(Pattern::quote).collect(Collectors.joining("|"));
    }

    /** The calls of wrappers in one file, with what folds their arguments. */
    private final class Site {
        private final String file;
        private final String text;
        private final Map<String, Resolve.Binding> wanted;
        private final Pass pass;
        private final boolean members;
        private List<FileInfo.Fn> fns = new ArrayList<>();
        private final List<FileInfo.Cls> classes = new ArrayList<>();
        private final List<Map<String, WebNode>> memberCalls = new ArrayList<>();
        private final List<FileInfo.Decl> types = new ArrayList<>();
        private final List<Local> locals = new ArrayList<>();
        private final List<Local> objects = new ArrayList<>();
        private final List<Named> templates = new ArrayList<>();
        private @Nullable Scopes scopes;
        private final List<Request> rows = new ArrayList<>();
        private final Map<Resolve.Binding, Set<Sink>> grown = new HashMap<>();
        private final Fold.Scope top;

        Site(
                String file,
                String text,
                Map<String, Resolve.Binding> wanted,
                Pass pass,
                boolean members) {
            this.members = members;
            this.file = file;
            this.text = text;
            this.wanted = wanted;
            this.pass = pass;
            this.top = requests.urlScope(file);
        }

        private void addIfWanted(List<Map<String, WebNode>> calls, Map<String, WebNode> row) {
            if (wanted.containsKey(row.get("fn").text())) {
                calls.add(row);
            }
        }

        Found read() {
            List<Map<String, WebNode>> calls = new ArrayList<>();
            List<Map<String, WebNode>> found =
                    new ArrayList<>(syntax.query(file, text, pass.query(members, wanted.keySet())));
            found.addAll(syntax.query(file, text, HttpRules.wrapperContext()));
            if (members) {
                found.addAll(syntax.query(file, text, HttpRules.wrapperTypes()));
            }
            for (Map<String, WebNode> row : found) {
                if (row.containsKey("args")) {
                    addIfWanted(calls, row);
                } else if (row.containsKey("margs")) {
                    memberCalls.add(row);
                } else if (row.containsKey("pn")) {
                    WebNode name = row.get("pn");
                    types.add(new FileInfo.Decl(name.text(), name.start(), row.get("pt")));
                } else if (row.containsKey("span_c")) {
                    WebNode span = row.get("span_c");
                    classes.add(
                            new FileInfo.Cls(row.get("cname").text(), span.start(), span.end()));
                } else if (row.containsKey("span_f")) {
                    fns.add(FileInfo.Fn.of(row));
                } else if (row.containsKey("ln")) {
                    WebNode name = row.get("ln");
                    locals.add(new Local(name.text(), name.start(), row.get("lv")));
                } else if (row.containsKey("on")) {
                    WebNode name = row.get("on");
                    objects.add(new Local(name.text(), name.start(), row.get("ov")));
                } else if (row.containsKey("tn")) {
                    WebNode name = row.get("tn");
                    Template t = template(row.get("tp"), row.get("tb"));
                    templates.add(new Named(name.text(), name.start(), t));
                }
            }
            fns = FileInfo.owned(fns, classes);
            for (Map<String, WebNode> call : calls) {
                site(call);
            }
            memberCalls.forEach(this::member);
            return new Found(rows, grown);
        }

        /**
         * A call of a method on a field or name of a stated type, or on {@code this}: the method of
         * that class, found by the type name as declared or imported.
         */
        private void member(Map<String, WebNode> call) {
            WebNode method = call.get("mn");
            Resolve.Binding t = holder(call, method);
            Resolve.Binding wrapper =
                    t == null
                            ? null
                            : new Resolve.Binding(t.file(), t.name() + "." + method.text());
            if (call.containsKey("mt")) {
                FileInfo.Fn around = FileInfo.enclosing(fns, method.start());
                wrapper =
                        around == null || around.owner().isEmpty()
                                ? null
                                : new Resolve.Binding(file, around.owner() + "." + method.text());
            }
            if (wrapper != null && pass.frontier.containsKey(wrapper)) {
                site(method, wrapper, call.get("margs"), call.containsKey("mt"));
            }
        }

        /**
         * The class whose method a member call names: by property chain, declared type or instance.
         */
        private Resolve.@Nullable Binding holder(Map<String, WebNode> call, WebNode method) {
            if (call.containsKey("mc")) {
                List<String> chain = chain(call.get("mc"));
                return chain.isEmpty() || "this".equals(chain.get(0))
                        ? null
                        : resolve.classAt(file, chain.get(0), chain.subList(1, chain.size()));
            }
            if (call.containsKey("mi")) {
                return resolve.bind(file, call.get("mi").text());
            }
            String receiver = receiver(call);
            if (receiver == null || call.containsKey("mt")) {
                return null;
            }
            String type = typeOf(receiver, method.start());
            if (type != null) {
                return resolve.bind(file, type);
            }
            Resolve.Binding made = resolve.instanceOf(file, receiver);
            return made != null ? made : inherited(classAt(method.start()), receiver);
        }

        private @Nullable String classAt(int at) {
            String in = null;
            for (FileInfo.Cls c : classes) {
                in = c.start() <= at && at < c.end() ? c.name() : in;
            }
            return in;
        }

        /** The class a field holds that a base class declares, some levels up. */
        private Resolve.@Nullable Binding inherited(@Nullable String cls, String field) {
            Resolve.Binding at = cls == null ? null : new Resolve.Binding(file, cls);
            for (int up = 0; up < DEPTH && at != null; up++) {
                String read = requests.text(at.file());
                // regex: the base class in the head of a class
                Matcher head =
                        Pattern.compile(
                                        "\\bclass\\s+"
                                                + Pattern.quote(at.name())
                                                + "\\b[^{]*?\\bextends\\s+(\\w+)")
                                .matcher(read == null ? "" : read);
                at = head.find() ? resolve.bind(at.file(), head.group(1)) : null;
                if (at == null) {
                    return null;
                }
                String type = fieldType(at, field);
                if (type != null) {
                    return resolve.bind(at.file(), type);
                }
            }
            return null;
        }

        private @Nullable String fieldType(Resolve.Binding cls, String field) {
            String read = requests.text(cls.file());
            if (read == null || !read.contains(field)) {
                return null;
            }
            List<Map<String, WebNode>> all =
                    new ArrayList<>(syntax.query(cls.file(), read, HttpRules.wrapperContext()));
            all.addAll(syntax.query(cls.file(), read, HttpRules.wrapperTypes()));
            WebNode in = null;
            for (Map<String, WebNode> row : all) {
                if (row.containsKey("span_c") && row.get("cname").text().equals(cls.name())) {
                    in = row.get("span_c");
                }
            }
            for (Map<String, WebNode> row : all) {
                WebNode name = row.get("pn");
                if (in != null
                        && name != null
                        && name.text().equals(field)
                        && in.start() <= name.start()
                        && name.start() < in.end()) {
                    return row.get("pt").text();
                }
            }
            return null;
        }

        /** The names of a chain {@code a.b.c}, empty when a part is not a plain name. */
        private List<String> chain(WebNode node) {
            if ("identifier".equals(node.kind())) {
                return new ArrayList<>(List.of(node.text()));
            }
            WebNode object = node.child("object");
            WebNode property = node.child("property");
            boolean plain =
                    "member_expression".equals(node.kind())
                            && object != null
                            && property != null
                            && "property_identifier".equals(property.kind());
            List<String> up = plain ? chain(object) : new ArrayList<>();
            if (!up.isEmpty()) {
                up.add(property.text());
            }
            return up;
        }

        /** The one type a name is declared with in the class around an offset, or null. */
        private @Nullable String typeOf(String name, int at) {
            FileInfo.Cls in = null;
            for (FileInfo.Cls c : classes) {
                if (c.start() <= at && at < c.end() && (in == null || c.start() > in.start())) {
                    in = c;
                }
            }
            Set<String> found = new HashSet<>();
            for (FileInfo.Decl d : types) {
                boolean same = in == null || (in.start() <= d.at() && d.at() < in.end());
                if (same && d.name().equals(name)) {
                    found.add(d.value().text());
                }
            }
            return found.size() == 1 ? found.iterator().next() : null;
        }

        private @Nullable String receiver(Map<String, WebNode> call) {
            for (String capture : List.of("mf", "mr")) {
                if (call.containsKey(capture)) {
                    return call.get(capture).text();
                }
            }
            return null;
        }

        private Template template(WebNode params, WebNode body) {
            return new Template(FileInfo.paramNames(params), returned(body));
        }

        private void site(Map<String, WebNode> call) {
            WebNode name = call.get("fn");
            Resolve.Binding wrapper = wanted.get(name.text());
            if (wrapper != null) {
                site(name, wrapper, call.get("args"), false);
            }
        }

        private void site(WebNode name, Resolve.Binding wrapper, WebNode argList, boolean self) {
            List<WebNode> args = named(argList);
            FileInfo.Fn around = FileInfo.enclosing(fns, name.start());
            List<@Nullable String> values = new ArrayList<>();
            for (WebNode a : args) {
                values.add(
                        Fold.foldOpen(a, new Names(around, Map.of(), new HashSet<>(), a.start())));
            }
            for (Sink s : pass.frontier.get(wrapper)) {
                send(s, args, values, around, name.line(), self);
            }
        }

        private void send(
                Sink sink,
                List<WebNode> args,
                List<@Nullable String> values,
                FileInfo.@Nullable Fn around,
                int line,
                boolean self) {
            String rel = Requests.tidy(Slots.fill(sink.template(), values));
            int lead = Slots.leading(rel);
            Verb verb = verb(sink, args, around, lead);
            boolean through = sink.through() && self && around != null && !around.owner().isEmpty();
            if (lead >= 0 || through) {
                boolean readable = verb.fixed() != null || verb.opts() >= 0;
                if (pass.grow && around != null && readable) {
                    grown.computeIfAbsent(
                                    new Resolve.Binding(file, around.key()), k -> new HashSet<>())
                            .add(
                                    new Sink(
                                            sink.base(),
                                            rel,
                                            verb.fixed(),
                                            verb.opts(),
                                            Requests.omittedVerb(sink, args, around, verb.opts()),
                                            sink.through()));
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
                return new Verb(sink.omitted(), -1);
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

        private Scopes scopes() {
            if (scopes == null) {
                scopes = Scopes.of(syntax, file, text);
            }
            return scopes;
        }

        /** The names an argument may use: parameters as slots, locals, objects, small functions. */
        private final class Names implements Fold.Scope {
            private final FileInfo.@Nullable Fn around;
            private final Map<String, String> bound;
            private final Set<String> active;
            private final int at;

            Names(
                    FileInfo.@Nullable Fn around,
                    Map<String, String> bound,
                    Set<String> active,
                    int at) {
                this.around = around;
                this.bound = Objects.requireNonNull(bound);
                this.active = Objects.requireNonNull(active);
                this.at = at;
            }

            @Override
            public @Nullable String value(String name) {
                String given = bound.get(name);
                if (given != null) {
                    return given;
                }
                if (!scopes().local(name, at)) {
                    return top.value(name);
                }
                int slot = around == null ? -1 : around.params().indexOf(name);
                if (slot >= 0 && scopes().boundBy(name, around.start(), around.end(), at)) {
                    return Slots.of(slot);
                }
                Local hit = only(locals, name, at);
                return hit != null && active.add("v:" + hit.at()) ? foldLocal(hit) : null;
            }

            private @Nullable String foldLocal(Local local) {
                try {
                    return Fold.foldOpen(
                            local.value(), new Names(around, bound, active, local.at()));
                } finally {
                    active.remove("v:" + local.at());
                }
            }

            @Override
            public @Nullable String member(String object, String property) {
                Local held = only(objects, object, at);
                WebNode value = held == null ? null : property(held.value(), property);
                if (value != null && !function(value)) {
                    return Fold.foldOpen(value, new Names(around, bound, active, value.start()));
                }
                // a local object is not the one of that name at the top
                return scopes().local(object, at) ? null : top.member(object, property);
            }

            @Override
            public @Nullable String call(String callee, List<String> args) {
                Template t = templateOf(callee, at);
                if (t == null || t.body() == null || !active.add("c:" + callee)) {
                    return null;
                }
                try {
                    Map<String, String> given = new HashMap<>();
                    for (int i = 0; i < t.params().size(); i++) {
                        given.put(t.params().get(i), i < args.size() ? args.get(i) : Fold.ANY);
                    }
                    return Fold.foldOpen(
                            t.body(), new Names(null, given, active, t.body().start()));
                } finally {
                    active.remove("c:" + callee);
                }
            }
        }

        /** The one declaration the name means at a use, or null. */
        private @Nullable Local only(List<Local> declared, String name, int use) {
            List<Local> hits =
                    declared.stream()
                            .filter(l -> l.name().equals(name) && scopes().sees(name, l.at(), use))
                            .toList();
            return hits.size() == 1 ? hits.get(0) : null;
        }

        private @Nullable Template templateOf(String callee, int use) {
            int dot = callee.indexOf('.');
            if (dot < 0) {
                List<Template> hits =
                        templates.stream()
                                .filter(t -> t.name().equals(callee))
                                .filter(t -> scopes().sees(callee, t.at(), use))
                                .map(Named::template)
                                .toList();
                return hits.size() == 1 ? hits.get(0) : null;
            }
            Local held = only(objects, callee.substring(0, dot), use);
            WebNode value = held == null ? null : property(held.value(), callee.substring(dot + 1));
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
    static @Nullable WebNode returned(@Nullable WebNode body) {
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
