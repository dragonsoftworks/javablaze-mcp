package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.ConfigKeys;
import com.dragonsoftworks.javablaze.index.ReceiverTyping;
import com.dragonsoftworks.javablaze.index.SourceIndex;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TypeUse;
import com.dragonsoftworks.javablaze.rules.spring.SpringListeners;
import com.dragonsoftworks.javablaze.rules.support.Names;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;

/** The by-name finders and row texts every verb shares; the one owner of how a hit reads. */
final class Lookup {

    /** The label every verb gives a library-inherited call site. */
    static final String LIBRARY_SUPERTYPE = "library supertype";


    final SourceIndex index;
    final ReceiverTyping typing;
    final ConfigKeys config;
    final SpringListeners listeners;

    Lookup(SourceIndex index) {
        this.index = index;
        this.typing = new ReceiverTyping(index);
        this.config = new ConfigKeys(index);
        this.listeners = new SpringListeners(index);
    }

    /** A call site that reaches a target; the tag says which overload it binds to. */
    record Hit(Site site, ReceiverTyping.Res res, String tag) {}

    /** A method inherited from a library supertype: no source declaration. */
    record LibraryCall(List<FType> owners, String member, Integer arity) {}

    /** A target text split into its owner part, member and optional parameter text. */
    private record Target(String owner, String member, String sig) {}

    // ---- targets

    List<FType> findTypes(String name) {
        String simple = Names.simple(name);
        return index.types(simple).stream()
                .filter(t ->
                        !name.contains(".") || t.fqn.endsWith(name) || t.display().endsWith(name))
                .toList();
    }

    /** The target split at its last dot; null when it has no owner part or an open parenthesis. */
    private static Target split(String target) {
        int paren = target.indexOf('(');
        if (paren >= 0 && !target.endsWith(")")) {
            return null;
        }
        String sig = paren < 0 ? null : target.substring(paren + 1, target.lastIndexOf(')'));
        String head = paren < 0 ? target : target.substring(0, paren);
        int dot = head.lastIndexOf('.');
        if (dot < 0) {
            return null;
        }
        String cleaned = Optional.ofNullable(sig).map(s -> s.replace(" ", "")).orElse(null);
        return new Target(head.substring(0, dot), head.substring(dot + 1), cleaned);
    }

    List<FMethod> findMethods(String target) {
        Target t = split(target);
        if (t == null) {
            return List.of();
        }
        List<FMethod> out = new ArrayList<>();
        for (FType type : findTypes(t.owner())) {
            for (FMethod m : type.methods) {
                if (m.name.equals(t.member())
                        && (t.sig() == null || String.join(",", m.params).equals(t.sig()))) {
                    out.add(m);
                }
            }
        }
        return out;
    }

    /** The library call a target names, or null when it names a declared method or none. */
    LibraryCall libraryCall(String target) {
        Target t = split(target);
        if (t == null || !findMethods(target).isEmpty()) {
            return null;
        }
        List<FType> owners =
                findTypes(t.owner()).stream()
                        .filter(o -> typing.librarySupertypeCall(o, t.member()))
                        .toList();
        if (owners.isEmpty()) {
            return null;
        }
        return new LibraryCall(owners, t.member(), t.sig() == null ? null : paramCount(t.sig()));
    }

    private static int paramCount(String sig) {
        if (sig.isEmpty()) {
            return 0;
        }
        int n = 1;
        int depth = 0;
        for (char c : sig.toCharArray()) {
            depth += c == '<' ? 1 : c == '>' ? -1 : 0;
            n += c == ',' && depth == 0 ? 1 : 0;
        }
        return n;
    }

    /** Library-inherited call sites of a method target; empty when the target is not one. */
    List<Hit> inheritedHits(String target) {
        LibraryCall lc = libraryCall(target);
        return lc == null ? List.of() : libraryHits(lc);
    }

    private List<Hit> libraryHits(LibraryCall lc) {
        List<Hit> hits = new ArrayList<>();
        for (Site s : index.sites(lc.member())) {
            if (lc.arity() != null && s.argc != lc.arity()) {
                continue;
            }
            boolean exact =
                    typing.receiverTypes(s).stream()
                            .anyMatch(r -> lc.owners().stream().anyMatch(o -> o.fqn.equals(r.fqn)));
            ReceiverTyping.Res r = exact ? typing.resolve(s) : null;
            if (r != null && r.candidates().isEmpty() && "library".equals(r.how())) {
                hits.add(new Hit(s, new ReceiverTyping.Res(List.of(), LIBRARY_SUPERTYPE), null));
            }
        }
        return byPosition(hits, h -> h.site().ctx.file.path, h -> h.site().line);
    }

    // ---- callers

    List<Hit> directCallers(List<FMethod> targets) {
        return callersIn(targets, index::sites);
    }

    /** Callers in test code: kept apart from the production rows and counts. */
    List<Hit> testCallers(List<FMethod> targets) {
        return callersIn(targets, index::testSites);
    }

    private List<Hit> callersIn(List<FMethod> targets, Function<String, List<Site>> sitesOf) {
        Set<String> names = new TreeSet<>();
        targets.forEach(m -> names.add(m.name));
        List<Hit> hits = new ArrayList<>();
        for (String name : names) {
            for (Site s : sitesOf.apply(name)) {
                reaching(s, typing.resolve(s), targets).ifPresent(hits::add);
            }
        }
        return byPosition(hits, h -> h.site().ctx.file.path, h -> h.site().line);
    }

    /** The hit when a candidate is a target or an overload of one that the site binds to. */
    private Optional<Hit> reaching(Site s, ReceiverTyping.Res r, List<FMethod> targets) {
        for (FMethod t : targets) {
            if (typing.wiredElsewhere(s, t)) {
                continue;
            }
            boolean near =
                    r.candidates().stream()
                            .anyMatch(c -> typing.reaches(c, t) || typing.overloadOf(c, t));
            ReceiverTyping.Bound b = near ? typing.bindOverload(s, t) : null;
            if (b != null && b.binds()) {
                return Optional.of(new Hit(s, r, b.tag()));
            }
        }
        return Optional.empty();
    }

    /** Sorts by file path, then line: the one order every row list uses. */
    static <T> List<T> byPosition(List<T> rows, Function<T, String> file, ToIntFunction<T> line) {
        List<T> sorted = new ArrayList<>(rows);
        sorted.sort(Comparator.comparing(file).thenComparingInt(line));
        return sorted;
    }

    /** One caller is sure when its site has one candidate and a known receiver. */
    static boolean sure(ReceiverTyping.Res r) {
        return r.candidates().size() == 1 && !r.how().isEmpty();
    }

    // ---- row text

    static String rel(String path) {
        return path.replace('\\', '/');
    }

    static String where(Site s) {
        return rel(s.ctx.file.path) + ":" + s.line;
    }

    /** The method of a context shown by its display, else the type that holds the initializer. */
    static String who(Ctx ctx) {
        return ctx.method != null ? ctx.method.display() : ctx.type.display();
    }

    private static String callerName(Site s) {
        Ctx ctx = s.ctx;
        return ctx.method != null
                ? ctx.method.owner.display() + "." + ctx.method.name
                : ctx.type.display() + " (initializer)";
    }

    static String annotations(Set<String> names) {
        return names.isEmpty() ? "" : " @" + String.join(" @", names);
    }

    static String row(Hit h) {
        return row(h, h.tag());
    }

    static String row(Hit h, String tag) {
        Site s = h.site();
        StringBuilder b =
                new StringBuilder("  ").append(where(s)).append(" calls ").append(callerName(s));
        b.append(s.methodRef ? " (method reference)" : "");
        String ambiguous =
                h.res().candidates().size() > 1
                        ? "ambiguous: "
                                + String.join(
                                        ", ",
                                        h.res().candidates().stream()
                                                .map(FMethod::display)
                                                .toList())
                        : null;
        return b.append(tags(h.res().how(), tag, ambiguous)).toString();
    }

    /** The bracket of the non-empty tags, or nothing when there are none. */
    static String tags(String... parts) {
        String joined = joinTags(parts);
        return joined.isEmpty() ? "" : "  [" + joined + "]";
    }

    /** The non-empty tags, joined. */
    static String joinTags(String... parts) {
        return Arrays.stream(parts)
                .filter(p -> p != null && !p.isEmpty())
                .collect(Collectors.joining("; "));
    }

    /** A source position row: {@code file:line text}. */
    static String at(String file, int line, String text) {
        return "  " + rel(file) + ":" + line + " " + text;
    }

    static String methodAt(FMethod m) {
        return m.display() + " " + rel(m.owner.file.path) + ":" + m.line;
    }

    // ---- types, routes, config

    /** Uses of a type by simple name whose name resolves, in scope, to one of the types. */
    List<TypeUse> typeUses(List<FType> types, String simple) {
        List<TypeUse> rows =
                index.typeUses(simple).stream()
                        .filter(u ->
                                typing.typeInScope(u.simple(), u.ctx().file, u.ctx().type).stream()
                                        .anyMatch(types::contains))
                        .toList();
        return byPosition(rows, u -> u.ctx().file.path, TypeUse::line);
    }

    List<Route> routesMatching(String substring) {
        return index.routes().stream()
                .filter(r -> r.path().contains(substring))
                .sorted(
                        Comparator.comparing(Route::path)
                                .thenComparing(Route::verb)
                                .thenComparing(Route::file)
                                .thenComparingInt(Route::line))
                .toList();
    }

    static String handlerText(Route r) {
        if (r.handler() != null) {
            return r.owner() + "." + r.handler();
        }
        if (r.functional() && r.endLine() > 0) {
            return "(lambda in " + r.owner() + "." + r.enclosing() + ")";
        }
        return null;
    }

    /** Whether the route's handler is the method, or its lambda holds the line in the method. */
    static boolean handles(Route r, FMethod by, int line) {
        if (!r.owner().equals(by.owner.display()) && !r.owner().endsWith("." + by.owner.simple)) {
            return false;
        }
        if (r.handler() != null) {
            return r.handler().equals(by.name)
                    && (r.recv() == null || r.recv().equals(by.owner.simple));
        }
        return r.enclosing().equals(by.name) && line >= r.line() && line <= r.endLine();
    }

    /** The {@code config key} block of a method bound to a key, or empty. */
    String configBlock(FMethod m) {
        ConfigKeys.Bound b = config.boundBy(m);
        if (b == null) {
            return "";
        }
        String key = b.bind().key();
        StringBuilder out = new StringBuilder("config key: ").append(key).append(" (field ");
        out.append(boundText(b)).append(", by name)\n");
        return out.append(configSites(key)).toString();
    }

    private static String boundText(ConfigKeys.Bound b) {
        return b.owner().display()
                + "."
                + b.bind().field()
                + " "
                + rel(b.owner().file.path)
                + ":"
                + b.bind().line();
    }

    /** The set and mention lines of a key as indented rows. */
    private String configSites(String key) {
        StringBuilder out = new StringBuilder();
        List<ConfigKeys.Line> rows = config.linesOf(key);
        for (boolean set : List.of(true, false)) {
            List<ConfigKeys.Line> part = rows.stream().filter(l -> l.set() == set).toList();
            if (!part.isEmpty()) {
                out.append(set ? "  set in:\n" : "  used as ${...} in:\n");
                part.forEach(l ->
                        out.append("    ")
                                .append(l.file())
                                .append(':')
                                .append(l.line())
                                .append('\n'));
            }
        }
        return out.toString();
    }

    /** A config key: the fields bound to it, their accessors' callers and the file lines. */
    String configKey(String key, String verb) {
        if (!config.known(key)) {
            return "Not found: " + key;
        }
        StringBuilder out = new StringBuilder("Read as: " + verb + " " + key + " (config key)\n");
        List<FMethod> accessors = new ArrayList<>();
        for (ConfigKeys.Bound b : config.boundTo(key)) {
            out.append("bound to: ").append(boundText(b)).append(" (by name)\n");
            accessors.addAll(config.accessors(b));
        }
        out.append(configSites(key));
        List<Hit> hits = directCallers(accessors);
        if (!hits.isEmpty()) {
            out.append("callers (" + hits.size() + ")\n");
        }
        hits.forEach(h -> out.append(row(h)).append('\n'));
        return out.toString();
    }
}
