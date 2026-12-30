package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.Request;
import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.HttpRules;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
     * options parameter out, null when its default cannot be read. {@code choice} marks one of
     * several URLs the same call can send. {@code member} names the function that sends it when the
     * wrapper only makes that one ({@link Factories}), else "".
     */
    record Sink(
            Clients.Base base,
            String template,
            @Nullable String verb,
            int opts,
            @Nullable String omitted,
            boolean through,
            boolean choice,
            String member) {

        /** The same with the verb taken from the parameter {@code opts}. */
        Sink with(int from, @Nullable String without) {
            return new Sink(base, template, verb, from, without, through, choice, member);
        }

        Sink behind(Clients.Base other) {
            return new Sink(other, template, verb, opts, omitted, through, choice, member);
        }

        /** What the URL puts before the parameter {@code slot} it ends with, or null. */
        @Nullable String before(int slot) {
            return Slots.before(head() + template, slot);
        }

        private String head() {
            return base.prefix() ? "" : base.text();
        }

        /**
         * Whether the request takes an argument. Of a choice between a parameter as it is and one
         * with something put before it, an argument that has all of its URL takes the first.
         */
        boolean takes(Set<Sink> all, List<List<String>> values) {
            int slot = Slots.last(head() + template);
            String given = slot < 0 || slot >= values.size() ? "" : values.get(slot).get(0);
            if (!choice || given.isEmpty() || Slots.leading(given) >= 0) {
                return true;
            }
            List<String> put =
                    all.stream()
                            .filter(Sink::choice)
                            .map(s -> s.before(slot))
                            .filter(Objects::nonNull)
                            .toList();
            boolean whole =
                    HttpRules.isAbsolute(given)
                            || put.stream().anyMatch(p -> !p.isEmpty() && given.startsWith(p));
            boolean asIs = put.stream().anyMatch(String::isEmpty);
            boolean other = put.stream().anyMatch(p -> !p.isEmpty());
            return !asIs || !other || whole == "".equals(before(slot));
        }
    }

    /** A verb read at a call: stated, or taken from the caller's own parameter {@code opts}. */
    private record Verb(@Nullable String fixed, int opts) {}

    /**
     * A call of a wrapper by an instance of {@code self}: its arguments; {@code own} when it calls
     * a method of {@code this}.
     */
    private record Call(
            List<WebNode> args,
            FileInfo.@Nullable Fn around,
            ClassFacts.@Nullable Type self,
            boolean own) {}

    private record Found(List<Request> rows, Map<Resolve.Binding, Set<Sink>> sinks) {
        static final Found NONE = new Found(List.of(), Map.of());
    }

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
                            .map(n -> n.substring(n.lastIndexOf('.') + 1))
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

        Found read(String file) {
            Syntax.Lang lang = Syntax.langOf(file);
            String text = lang == null || lang == Syntax.Lang.HTML ? null : requests.text(file);
            if (text == null) {
                return Found.NONE;
            }
            boolean members = !methods.isEmpty() && member.matcher(text).find();
            // the text test only skips a file that has no call; the names are bound below
            Set<String> mentioned = called(file, text, plain);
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

    /** The names a file may call: {@code known} ones, and those it imports from the project. */
    Set<String> called(String file, String text, Set<String> known) {
        return called(file, text, known, CALLED);
    }

    /** The names a file imports from the project and uses as group 1 of a pattern. */
    Set<String> imported(String file, String text, Pattern use) {
        return called(file, text, Set.of(), use);
    }

    private Set<String> called(String file, String text, Set<String> known, Pattern use) {
        Set<String> out = new HashSet<>(known);
        Matcher m = IMPORT.matcher(text);
        while (m.find()) {
            if (resolve.module(file, m.group(2)) != null) {
                out.addAll(matches(WORD, m.group(1), 0));
            }
        }
        out.retainAll(matches(use, text, 1));
        return out;
    }

    private static Set<String> matches(Pattern pattern, String text, int group) {
        Set<String> out = new HashSet<>();
        Matcher m = pattern.matcher(text);
        while (m.find()) {
            out.add(m.group(group));
        }
        return out;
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
        private @Nullable Map<Integer, String> named;
        private final List<Request> rows = new ArrayList<>();
        private final Map<Resolve.Binding, Set<Sink>> grown = new HashMap<>();

        Site(
                String file,
                String text,
                Map<String, Resolve.Binding> wanted,
                Pass pass,
                boolean members) {
            this.members = members;
            this.file = Objects.requireNonNull(file);
            this.text = Objects.requireNonNull(text);
            this.wanted = Objects.requireNonNull(wanted);
            this.pass = Objects.requireNonNull(pass);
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
                    classes.add(FileInfo.Cls.of(row));
                } else if (row.containsKey("span_f")) {
                    fns.add(FileInfo.Fn.of(row));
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
            int start = call.get("span_fn").start();
            if (call.containsKey("mt")) {
                site(method, start, null, call.get("margs"));
                return;
            }
            Resolve.Binding held = objectMethod(call, method);
            Resolve.Binding t = held == null ? holder(call, method) : null;
            if (held != null) {
                site(method, start, held, call.get("margs"));
            } else if (t != null) {
                String key = t.name() + "." + method.text();
                site(method, start, new Resolve.Binding(t.file(), key), call.get("margs"));
            }
        }

        /** The wrapper a member call names in a top-level constant object, or null. */
        private Resolve.@Nullable Binding objectMethod(Map<String, WebNode> call, WebNode method) {
            WebNode receiver = call.containsKey("mc") ? call.get("mc") : call.get("mr");
            List<String> chain = receiver == null ? List.of() : chain(receiver);
            Resolve.Binding b = chain.isEmpty() ? null : resolve.bind(file, chain.get(0));
            if (b == null) {
                return null;
            }
            List<String> names = new ArrayList<>(chain);
            names.set(0, b.name());
            names.add(method.text());
            Resolve.Binding key = new Resolve.Binding(b.file(), String.join(".", names));
            boolean known =
                    pass.frontier.containsKey(key)
                            && !requests.info(file).scopes().local(chain.get(0), method.start());
            return known ? key : null;
        }

        /** The method {@code this.m} names in an instance of {@code self}, or null. */
        private Resolve.@Nullable Binding ownMethod(
                WebNode method, FileInfo.@Nullable Fn around, ClassFacts.@Nullable Type self) {
            if (self != null) {
                return self.binding(method.text());
            }
            if (around == null) {
                return null;
            }
            String own = requests.wrapperOf(file, around, null).name();
            int dot = own.lastIndexOf('.');
            return dot < 0
                    ? null
                    : new Resolve.Binding(file, own.substring(0, dot + 1) + method.text());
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
            if (receiver == null) {
                return null;
            }
            String type = typeOf(receiver, method.start());
            if (type != null) {
                return resolve.bind(file, type);
            }
            Resolve.Binding made = resolve.instanceOf(file, receiver);
            return made != null
                    ? made
                    : inherited(FileInfo.classAt(classes, method.start()), receiver);
        }

        /** The class a field holds that a base class declares, some levels up. */
        private Resolve.@Nullable Binding inherited(FileInfo.@Nullable Cls cls, String field) {
            if (cls == null || !requests.classes().mayExtend(file)) {
                return null;
            }
            ClassFacts.Type own = requests.classes().facts(file).at(cls.start());
            for (ClassFacts.Type up : requests.classes().chain(own)) {
                String type = up.equals(own) ? null : fieldType(up.binding(), field);
                if (type != null) {
                    return resolve.bind(up.file(), type);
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
            FileInfo.Cls in = FileInfo.classAt(classes, at);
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

        private void site(Map<String, WebNode> call) {
            WebNode name = call.get("fn");
            Resolve.Binding wrapper = wanted.get(name.text());
            if (wrapper != null) {
                site(name, name.start(), wrapper, call.get("args"));
            }
        }

        /**
         * What a call of a wrapper sends, for each class whose instances make it; the wrapper is
         * null for a method of {@code this}. {@code start} is where the called expression starts.
         */
        private void site(
                WebNode name, int start, Resolve.@Nullable Binding wrapper, WebNode argList) {
            FileInfo.Fn around = FileInfo.enclosing(fns, name.start());
            List<WebNode> args = FileInfo.named(argList);
            List<ClassFacts.@Nullable Type> running =
                    requests.classes()
                            .running(file, FileInfo.classAt(classes, name.start()), around);
            List<Classes.Sent> sent = new ArrayList<>();
            for (ClassFacts.Type self : running) {
                Resolve.Binding called = wrapper == null ? ownMethod(name, around, self) : wrapper;
                Set<Sink> reached = called == null ? null : pass.frontier.get(called);
                if (reached == null) {
                    continue;
                }
                Call call = new Call(args, around, self, wrapper == null);
                Requests.Defaults defaults = requests.defaults(called);
                Map<String, Set<Sink>> byMember =
                        reached.stream()
                                .collect(
                                        Collectors.groupingBy(
                                                Sink::member, TreeMap::new, Collectors.toSet()));
                byMember.forEach((member, sinks) -> {
                    String function = function(name, member);
                    String type = statesVerb(sinks, args) ? types().get(start) : null;
                    sent(sinks, call, defaults)
                            .forEach((verb, urls) ->
                                    Requests.paths(urls.stream().sorted()).stream()
                                            .map(u ->
                                                    new Request(
                                                            verb,
                                                            u,
                                                            file,
                                                            name.line(),
                                                            function,
                                                            type))
                                            .forEach(r -> sent.add(new Classes.Sent(self, r))));
                });
            }
            rows.addAll(Classes.kept(running, sent));
        }

        /** Whether a call gives the method itself as an argument: {@code request('GET', url)}. */
        private static boolean statesVerb(Set<Sink> reached, List<WebNode> args) {
            return reached.stream()
                    .filter(s -> s.verb() == null && s.opts() >= 0 && s.opts() < args.size())
                    .anyMatch(s -> "string".equals(args.get(s.opts()).kind()));
        }

        private Map<Integer, String> types() {
            if (named == null) {
                named = CallTypes.of(syntax, file, text);
            }
            return named;
        }

        /** The function that sends: around the call, or the one a factory makes for a constant. */
        private String function(WebNode name, String member) {
            String made = member.isEmpty() ? null : requests.info(file).madeAt(name.start());
            return made == null ? requests.functionAt(file, name.start()) : made + "." + member;
        }

        /** The paths one call sends through the wrapper's requests, by verb. */
        private Map<String, List<String>> sent(
                Set<Sink> reached, Call call, Requests.Defaults defaults) {
            List<List<String>> values =
                    requests.callValues(file, call.args(), call.around(), call.self(), defaults);
            Map<String, List<String>> paths = new TreeMap<>();
            for (Sink s : reached) {
                if (s.takes(reached, values)) {
                    List<String> filled = Slots.fills(s.template(), values);
                    Sink sink = s.behind(s.base().of(filled));
                    List<String> urls = Requests.tidy(filled);
                    boolean outside =
                            pass.grow && !s.through() && outside(sink, call, urls, defaults);
                    urls.stream()
                            .filter(u -> !outside || !Factories.open(u))
                            .forEach(u -> send(sink, call, u, paths));
                }
            }
            return paths;
        }

        /** Whether the path comes from a function further out: then that one is a wrapper. */
        private boolean outside(
                Sink sink, Call call, List<String> urls, Requests.Defaults defaults) {
            String verb = verb(sink, call.args(), null, -1).fixed();
            Factories.Factory factory =
                    verb == null
                            ? null
                            : Factories.around(
                                    call.around(),
                                    fns,
                                    urls,
                                    f ->
                                            Requests.tidy(
                                                    Slots.fills(
                                                            sink.template(),
                                                            requests.callValues(
                                                                    file,
                                                                    call.args(),
                                                                    f,
                                                                    call.self(),
                                                                    defaults))));
            if (factory != null) {
                grown.computeIfAbsent(
                                requests.wrapperOf(file, factory.fn(), call.self()),
                                k -> new HashSet<>())
                        .addAll(factory.sinks(sink.base(), verb));
            }
            return factory != null;
        }

        /** Adds the path a call sends by its verb, or makes the function around a wrapper too. */
        private void send(Sink sink, Call call, String rel, Map<String, List<String>> paths) {
            FileInfo.Fn around = call.around();
            int lead = Slots.leading(rel);
            // a glued wrapper passed its caller's own parameter makes that caller one too
            int slot = lead < 0 && Slots.glued(sink.template()) >= 0 ? Slots.glued(rel) : lead;
            Verb verb = verb(sink, call.args(), around, slot);
            boolean through =
                    sink.through() && call.own() && around != null && !around.owner().isEmpty();
            if (slot >= 0 || through) {
                boolean readable = verb.fixed() != null || verb.opts() >= 0;
                if (pass.grow && around != null && readable) {
                    String omitted = Requests.omittedVerb(sink, call.args(), around, verb.opts());
                    grown.computeIfAbsent(
                                    requests.wrapperOf(file, around, call.self()),
                                    k -> new HashSet<>())
                            .add(
                                    new Sink(
                                            sink.base(),
                                            rel,
                                            verb.fixed(),
                                            verb.opts(),
                                            omitted,
                                            sink.through(),
                                            sink.choice(),
                                            sink.member()));
                }
                return;
            }
            if (!sink.member().isEmpty() && Slots.blank(rel)) {
                // a factory given a path that is not known says nothing
                return;
            }
            String path = verb.fixed() == null ? null : sink.base().full(Slots.open(rel));
            if (path != null) {
                paths.computeIfAbsent(verb.fixed(), k -> new ArrayList<>()).add(path);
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
            // a wrapper that takes the verb before the URL has no options after it
            boolean first = sink.opts() < Slots.last(sink.template());
            int next = lead < 0 || first ? -1 : Requests.afterUrl(around.params(), lead, null);
            return new Verb(null, own >= 0 ? own : next);
        }

        /** The one options parameter (by name) among a call's arguments, or -1. */
        private int passedOptions(WebNode call, FileInfo.Fn around, int lead) {
            WebNode args = call.child("arguments");
            List<Integer> found = new ArrayList<>();
            for (WebNode a : args == null ? List.<WebNode>of() : FileInfo.named(args)) {
                int at = "identifier".equals(a.kind()) ? around.params().indexOf(a.text()) : -1;
                if (at >= 0 && at != lead && HttpRules.OPTION_PARAMS.contains(a.text())) {
                    found.add(at);
                }
            }
            return found.size() == 1 ? found.get(0) : -1;
        }
    }
}
