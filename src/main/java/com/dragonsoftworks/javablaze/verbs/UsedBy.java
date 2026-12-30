package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.ConfigKeys;
import com.dragonsoftworks.javablaze.index.web.Join;
import com.dragonsoftworks.javablaze.index.web.ts.Symbols;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.MemberUse;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TypeUse;
import com.dragonsoftworks.javablaze.model.web.PathRef;
import com.dragonsoftworks.javablaze.model.web.Request;
import com.dragonsoftworks.javablaze.model.web.WebDecl;
import com.dragonsoftworks.javablaze.model.web.WebSymbol;
import com.dragonsoftworks.javablaze.model.web.WebUse;
import com.dragonsoftworks.javablaze.rules.spring.SpringListeners;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** {@code used_by}: what uses a method, route, type or config key, level by level upward. */
record UsedBy(Lookup lookup) {

    static final int DEPTH = 5;
    static final int ROW_BUDGET = 1200;

    private static final String PATH_REF = "path reference";

    /** The rows so far, the methods already walked, and the callers left for the next level. */
    private static final class Walk {
        final List<Reach> rows = new ArrayList<>();
        final Set<FMethod> seen = new HashSet<>();
        final List<FMethod> frontier = new ArrayList<>();
        final List<FMethod> later = new ArrayList<>();
        List<FType> named = List.of();
        final List<Reach> webTests = new ArrayList<>();
        // the target is test code: the walk stays in test files
        boolean tests;
        // the target is a type: a call no text writes does not name it
        boolean ofType;

        String how() {
            return tests ? "test" : null;
        }
    }

    /** What a target names: a route, methods, types, inherited library calls or a config key. */
    private record Resolved(
            List<Route> routes,
            List<FMethod> methods,
            List<FType> types,
            List<Lookup.Hit> inherited,
            List<Lookup.Member> members,
            boolean key) {

        boolean none() {
            return routes.isEmpty()
                    && methods.isEmpty()
                    && types.isEmpty()
                    && inherited.isEmpty()
                    && members.isEmpty()
                    && !key;
        }
    }

    /** A web declaration to walk from at a depth; null when a use stands in none. */
    private record Queued(WebSymbol by, int depth) {}

    private Resolved resolve(String target) {
        List<Route> routes = Grammar.isRoute(target) ? lookup.routesAt(target) : List.of();
        List<FMethod> methods = methodsOf(target, routes);
        boolean plain = methods.isEmpty() && routes.isEmpty();
        List<FType> types = plain ? lookup.findTypes(target) : List.of();
        List<Lookup.Member> members = memberTargets(target, routes, types);
        boolean bare = plain && types.isEmpty() && members.isEmpty();
        List<Lookup.Hit> inherited = bare ? lookup.inheritedHits(target) : List.of();
        boolean key = bare && inherited.isEmpty() && lookup.config.known(target);
        return new Resolved(
                routes,
                key ? lookup.accessors(target) : methods,
                types,
                inherited,
                key ? lookup.boundMembers(target) : members,
                key);
    }

    /** Members a target names. A name without parameters stands for a field and a method alike. */
    private List<Lookup.Member> memberTargets(
            String target, List<Route> routes, List<FType> types) {
        boolean free = routes.isEmpty() && types.isEmpty();
        return free && target.indexOf('(') < 0 ? lookup.findMembers(target) : List.of();
    }

    String of(String target, int depth, int page) {
        int max = Math.max(1, Math.min(depth == 0 ? 1 : depth, DEPTH));
        Resolved r = resolve(target);
        List<WebDecl> webTypes = webTypes(target, r);
        List<WebSymbol> web = webSymbols(target, r);
        if (r.none() && webTypes.isEmpty() && web.isEmpty()) {
            // test code answers only for a name main code does not have, parameters aside
            Resolved test = lookup.inMain(target) ? r : resolveTest(target);
            return test.none() ? lookup.notFound(target) : ofTest(target, test, max, page);
        }
        StringBuilder out = new StringBuilder();
        targetLines(out, target, r);
        boolean shown = r.none() && webTypes.isEmpty() && webTargetLines(out, target, web);
        List<FMethod> generated = generatedFor(r.members());
        Walk w = walk(target, r, generated, webTypes, web, max);
        List<Reach> rows = sorted(w.rows);
        rows.addAll(fold(testRows(r, generated, w)));
        if (rows.isEmpty()) {
            unusedTarget(out, r, shown ? List.of() : web);
        }
        String tests = tests(r, testsTarget(r, generated, w, web, webTypes), rows, page);
        if (page > 1 && !tests.isEmpty() && rows.size() <= (page - 1) * Reply.CAP) {
            // only the tests go on
            out.append("used_by (").append(rows.size()).append(")\n");
        } else {
            Reply.sectionOrZero(out, "used_by", rows.stream().map(UsedBy::text).toList(), page);
        }
        return out.append(tests).toString();
    }

    private Walk walk(
            String target,
            Resolved r,
            List<FMethod> generated,
            List<WebDecl> webTypes,
            List<WebSymbol> web,
            int max) {
        Walk w = new Walk();
        seeds(target, r, generated, w);
        walkUp(w, max);
        requestRows(r.routes(), w);
        String webName = webName(target, r);
        typedRows(webName, w);
        webTypeRows(webName, webTypes, w);
        pathRefRows(r.routes()::contains, 1, w);
        r.methods().forEach(m -> handlerRequests(m, 1, max, w));
        webUses(web, webTypes, max, w);
        if (r.key()) {
            keyRows(target, w);
        }
        return w;
    }

    Brief.Uses uses(String name) {
        Resolved r = resolve(name);
        return uses(name, r, webTypes(name, r), webSymbols(name, r));
    }

    Brief.Uses uses(String name, Source.Named d) {
        Resolved r = new Resolved(List.of(), d.methods(), d.types(), List.of(), d.members(), false);
        return uses(name, r, List.of(), d.web());
    }

    private Brief.Uses uses(String name, Resolved r, List<WebDecl> types, List<WebSymbol> web) {
        if (r.none() && types.isEmpty() && web.isEmpty()) {
            return Brief.Uses.NONE;
        }
        List<FMethod> generated = generatedFor(r.members());
        Walk w = walk(name, r, generated, types, web, 1);
        return new Brief.Uses(sorted(w.rows), List.of(testsTarget(r, generated, w, web, types)));
    }

    /** Several web declarations, or one the name only selects: says which answer. */
    private static boolean webTargetLines(StringBuilder out, String target, List<WebSymbol> web) {
        boolean open = web.size() > 1 || web.stream().anyMatch(d -> !d.name().equals(target));
        if (open) {
            web.forEach(d -> out.append(Lookup.targetRow(d.name(), d.file(), d.line())));
        }
        return open;
    }

    private static Set<String> testFiles(List<Reach> rows) {
        return rows.stream()
                .filter(u -> u.how() != null && u.how().endsWith("test"))
                .map(Reach::file)
                .collect(Collectors.toSet());
    }

    /** The tests of the target; a config key and test code have none. */
    private String tests(Resolved r, Tests.Target target, List<Reach> rows, int page) {
        boolean testOnly =
                r.none() && target.web().stream().allMatch(d -> lookup.index.symbols().test(d));
        StringBuilder out = new StringBuilder();
        if (!r.key() && !testOnly) {
            new Tests(lookup).section(out, target, testFiles(rows), Math.max(page, 1));
        }
        return out.toString();
    }

    private Tests.Target testsTarget(
            Resolved r, List<FMethod> generated, Walk w, List<WebSymbol> web, List<WebDecl> types) {
        List<FMethod> methods = new ArrayList<>(r.methods());
        methods.addAll(generated);
        List<FMethod> users =
                r.inherited().stream()
                        .map(h -> h.site().ctx.method)
                        .filter(Objects::nonNull)
                        .toList();
        Set<WebSymbol> declared = new LinkedHashSet<>(web);
        types.forEach(t -> declared.addAll(lookup.index.symbols().find(t.name())));
        return new Tests.Target(
                r.routes(),
                methods,
                r.types(),
                r.members(),
                w.named,
                users,
                onward(r),
                List.copyOf(declared));
    }

    /** What goes on from a field beside a method of its name would drown that method's callers. */
    private static boolean onward(Resolved r) {
        return r.key() || r.methods().stream().allMatch(m -> m.recordAccessor);
    }

    /** As #resolve, among the test types; a route or a config key is never one. */
    private Resolved resolveTest(String target) {
        List<FMethod> methods = lookup.findMethods(target, lookup::findTestTypes);
        List<FType> types = methods.isEmpty() ? lookup.findTestTypes(target) : List.of();
        List<Lookup.Member> members =
                methods.isEmpty() && types.isEmpty() && target.indexOf('(') < 0
                        ? lookup.findMembers(target, lookup::findTestTypes)
                        : List.of();
        return new Resolved(List.of(), methods, types, List.of(), members, false);
    }

    /** The users of a test target: main code cannot name test code, so every row is a test one. */
    private String ofTest(String target, Resolved r, int max, int page) {
        StringBuilder out = new StringBuilder();
        targetLines(out, target, r);
        Walk w = new Walk();
        w.tests = true;
        seeds(target, r, generatedFor(r.members()), w);
        walkUp(w, max);
        List<Reach> rows = sorted(w.rows);
        if (rows.isEmpty()) {
            unusedTarget(out, r, List.of());
        }
        Reply.sectionOrZero(out, "used_by", rows.stream().map(UsedBy::text).toList(), page);
        return out.toString();
    }

    /** Folded to one row per user, by depth then place. */
    private static List<Reach> sorted(List<Reach> found) {
        List<Reach> rows = fold(found);
        rows.sort(
                Comparator.comparingInt(Reach::depth)
                        .thenComparing(Reach::file)
                        .thenComparingInt(Reach::line)
                        .thenComparing(Reach::who));
        return rows;
    }

    /** The lines that say what the typed name resolved to, where that is not plain. */
    private void targetLines(StringBuilder out, String target, Resolved r) {
        boolean methods = r.routes().isEmpty() && r.types().size() <= 1;
        out.append(lookup.routeTargets(r.routes()));
        if (r.routes().isEmpty() && r.types().size() > 1) {
            r.types().forEach(t -> out.append(Lookup.targetRow(t.fqn, t.file.path, t.line)));
        }
        if (methods && !r.methods().isEmpty() && !r.key()) {
            out.append(Lookup.methodTargets(target, r.methods()));
        }
        if (r.members().size() > 1 && !r.key()) {
            r.members().forEach(m -> out.append(memberTarget(m)));
        }
    }

    /** With no rows at all, a single target still shows where it is. */
    private static void unusedTarget(StringBuilder out, Resolved r, List<WebSymbol> web) {
        if (r.none() && web.size() == 1) {
            WebSymbol d = web.get(0);
            out.append(Lookup.targetRow(d.name(), d.file(), d.line()));
        }
        if (r.members().size() == 1 && r.methods().isEmpty()) {
            out.append(memberTarget(r.members().get(0)));
        }
    }

    private static String memberTarget(Lookup.Member m) {
        return Lookup.targetRow(m.display(), m.owner().file.path, m.member().line());
    }

    /** The first level of the walk: the methods to walk up from and the direct rows. */
    private void seeds(String target, Resolved r, List<FMethod> generated, Walk w) {
        w.frontier.addAll(r.methods());
        if (r.routes().isEmpty()) {
            w.named =
                    w.tests
                            ? lookup.inheritingOwners(target, lookup::findTestTypes)
                            : lookup.inheritingOwners(target);
        }
        w.frontier.addAll(generated);
        r.inherited().forEach(h -> seed(w, h.site(), Lookup.LIBRARY_SUPERTYPE));
        r.types().forEach(t -> typeSeeds(t, w));
        if (!w.tests) {
            r.types().forEach(t -> listenerRows(t, w));
        }
        boolean onward = onward(r);
        for (MemberUse u : lookup.memberUses(r.members(), w.tests)) {
            w.rows.add(Reach.at(u, w.how()));
            if (onward) {
                later(w, u.ctx().method);
            }
        }
        if (!w.tests) {
            for (FMethod m : new NamedUses(lookup).users(r.members())) {
                w.rows.add(
                        new Reach(
                                Lookup.rel(m.owner.file.path),
                                m.line,
                                m.display(),
                                1,
                                NamedUses.TAG,
                                true));
                later(w, m);
            }
        }
        w.seen.addAll(w.frontier);
    }

    private void keyRows(String key, Walk w) {
        for (ConfigKeys.Bound b : lookup.config.boundTo(key)) {
            w.rows.add(
                    new Reach(
                            Lookup.rel(b.owner().file.path),
                            b.bind().line(),
                            Lookup.boundName(b),
                            1,
                            null));
        }
        lookup.config
                .linesOf(key)
                .forEach(l -> w.rows.add(new Reach(Lookup.rel(l.file()), l.line(), key, 1, null)));
    }

    /** The users in test code, kept apart from the production rows. */
    private List<Reach> testRows(Resolved r, List<FMethod> generated, Walk w) {
        List<Reach> tests = new ArrayList<>();
        lookup.narrowed(lookup.testCallers(r.methods()), w.named)
                .forEach(h -> tests.add(Reach.at(h.site(), 1, "test")));
        lookup.testCallers(generated).forEach(h -> tests.add(Reach.at(h.site(), 1, "test")));
        lookup.memberUses(r.members(), true).forEach(u -> tests.add(Reach.at(u, "test")));
        tests.addAll(w.webTests);
        r.types()
                .forEach(t ->
                        lookup.typeUses(List.of(t), t.simple, true)
                                .forEach(u -> tests.add(Reach.at(u, "test"))));
        return tests;
    }

    /**
     * The Lombok getter, setter and builder methods of the target fields: their callers use the
     * field.
     */
    private static List<FMethod> generatedFor(List<Lookup.Member> members) {
        List<FMethod> out = new ArrayList<>();
        for (Lookup.Member m : members) {
            out.addAll(m.owner().lombokMethods(m.member().name()));
        }
        return out;
    }

    static List<Reach> fold(List<Reach> rows) {
        Map<String, SortedSet<Integer>> lines = new HashMap<>();
        for (Reach r : rows) {
            if (r.fold()) {
                lines.computeIfAbsent(key(r), k -> new TreeSet<>()).add(r.line());
            }
        }
        List<Reach> out = new ArrayList<>();
        Set<String> done = new HashSet<>();
        for (Reach r : rows) {
            if (r.fold()) {
                if (done.add(key(r))) {
                    List<Integer> ls = new ArrayList<>(lines.get(key(r)));
                    List<Integer> also = ls.subList(1, ls.size());
                    out.add(
                            new Reach(
                                    r.file(),
                                    ls.get(0),
                                    r.who(),
                                    r.depth(),
                                    r.how(),
                                    true,
                                    List.copyOf(also)));
                }
            } else {
                out.add(r);
            }
        }
        return out;
    }

    private static String key(Reach r) {
        return r.file() + "|" + r.who() + "|" + r.depth() + "|" + r.how();
    }

    /** Web requests that reach the routes: depth 1, the join hop does not count. */
    private void requestRows(List<Route> routes, Walk w) {
        for (Join.Edge e : lookup.webEdges()) {
            if (routes.contains(e.route())) {
                Request q = e.request();
                w.rows.add(new Reach(q.file(), q.line(), q.verb() + " " + q.url(), 1, typeTag(q)));
            }
        }
    }

    /** The web name of a target: the simple name when it names a Java type. */
    private static String webName(String target, Resolved r) {
        return r.types().isEmpty() ? target : r.types().get(0).simple;
    }

    /** The web declarations a plain name stands for, when it is no route or method. */
    private List<WebDecl> webTypes(String target, Resolved r) {
        String name = webName(target, r);
        boolean plain = r.routes().isEmpty() && r.methods().isEmpty() && !r.key();
        if (!plain || !name.matches(WebSymbol.IDENTIFIER)) {
            return List.of();
        }
        return lookup.index.webDecls().stream().filter(d -> d.name().equals(name)).toList();
    }

    /** The declaration rows of a web type and of the schema it stands for. */
    private void webTypeRows(String target, List<WebDecl> decls, Walk w) {
        decls.forEach(d -> w.rows.add(new Reach(d.file(), d.line(), d.name(), 1, "type")));
        if (decls.size() == 1) {
            // an alias and its schema stand for one thing: both rows, and the uses of both
            lookup.index
                    .webLinks(target)
                    .forEach(d -> w.rows.add(new Reach(d.file(), d.line(), d.name(), 1, "type")));
        }
    }

    /**
     * The TypeScript declarations a target names. Beside a Java member only the fields of a
     * generated client model count: they are the same field on the wire.
     */
    private List<WebSymbol> webSymbols(String target, Resolved r) {
        if (!r.routes().isEmpty() || r.key() || lookup.index.webFiles().isEmpty()) {
            return List.of();
        }
        List<WebSymbol> all = lookup.webSymbols(webName(target, r));
        if (r.none() || !r.types().isEmpty()) {
            return all;
        }
        boolean field = !r.members().isEmpty();
        return field
                ? all.stream().filter(d -> lookup.index.symbols().generated(d)).toList()
                : List.of();
    }

    /** The uses of web declarations, then of what uses them, level by level. */
    private void webUses(List<WebSymbol> targets, List<WebDecl> types, int max, Walk w) {
        if (lookup.index.webFiles().isEmpty()) {
            return;
        }
        Symbols symbols = lookup.index.symbols();
        List<WebSymbol> level = new ArrayList<>(targets);
        List<WebDecl> links =
                types.size() == 1 ? lookup.index.webLinks(types.get(0).name()) : List.of();
        Set<String> declared = new HashSet<>();
        Stream.concat(types.stream(), links.stream())
                .forEach(d -> declared.add(d.file() + "\0" + d.line() + "\0" + d.name()));
        links.forEach(l -> level.addAll(symbols.find(l.name())));
        Set<WebSymbol> seen = new HashSet<>(level);
        Map<Integer, List<WebSymbol>> byDepth = new HashMap<>();
        byDepth.put(1, level);
        queueSenders(w, max, seen, byDepth);
        for (int depth = 1; depth <= max && w.rows.size() <= ROW_BUDGET; depth++) {
            for (WebSymbol t : byDepth.getOrDefault(depth, List.of())) {
                String of =
                        targets.size() > 1 && depth == 1 ? "of " + t.file() + ":" + t.line() : null;
                usesOf(t, depth, of, w, max, declared).forEach(by -> queue(by, seen, byDepth));
            }
        }
    }

    /** The functions that send a request the Java walk reached walk on from the next depth. */
    private void queueSenders(
            Walk w, int max, Set<WebSymbol> seen, Map<Integer, List<WebSymbol>> byDepth) {
        Symbols symbols = lookup.index.symbols();
        for (Reach r : List.copyOf(w.rows)) {
            if (r.depth() < max) {
                queue(new Queued(symbols.around(r.file(), r.line()), r.depth() + 1), seen, byDepth);
            }
        }
    }

    /** Adds the uses of a declaration as rows; answers what walks on at the next depth. */
    private List<Queued> usesOf(
            WebSymbol t, int depth, String of, Walk w, int max, Set<String> declared) {
        Symbols symbols = lookup.index.symbols();
        List<Queued> onward = new ArrayList<>();
        for (WebUse u : symbols.uses(t)) {
            if (declared.contains(u.file() + "\0" + u.line() + "\0" + u.who())) {
                continue;
            }
            useRow(u, depth, of, w);
            if (!u.test() && depth < max) {
                onward.add(new Queued(symbols.around(u), depth + 1));
            }
        }
        return onward;
    }

    private static void queue(
            Queued next, Set<WebSymbol> seen, Map<Integer, List<WebSymbol>> byDepth) {
        if (next.by() != null && seen.add(next.by())) {
            byDepth.computeIfAbsent(next.depth(), k -> new ArrayList<>()).add(next.by());
        }
    }

    /** A use in test code counts only for the target itself. */
    private static void useRow(WebUse u, int depth, String of, Walk w) {
        String how = join(of, u.template() ? "template" : null, u.test() ? "test" : null);
        Reach row = new Reach(u.file(), u.line(), u.who(), depth, how, true);
        if (u.test() && depth == 1) {
            w.webTests.add(row);
        }
        if (!u.test()) {
            w.rows.add(row);
        }
    }

    private static String join(String... tags) {
        String all = Stream.of(tags).filter(Objects::nonNull).collect(Collectors.joining("; "));
        return all.isEmpty() ? null : all;
    }

    /** Joined web calls that literally name the type. */
    private void typedRows(String target, Walk w) {
        for (Join.Edge e : lookup.webEdges()) {
            Request q = e.request();
            if (target.equals(q.type())) {
                w.rows.add(new Reach(q.file(), q.line(), q.verb() + " " + q.url(), 1, typeTag(q)));
            }
        }
    }

    private static String typeTag(Request q) {
        return q.type() == null ? null : "type " + q.type();
    }

    /** String literals in web code that equal a route path: the verb is unknown, so tagged. */
    private void pathRefRows(Predicate<Route> wanted, int depth, Walk w) {
        for (PathRef p : lookup.index.pathRefs()) {
            Reach row = new Reach(p.file(), p.line(), p.path(), depth, PATH_REF);
            if (wanted.test(p.route()) && !w.rows.contains(row)) {
                w.rows.add(row);
            }
        }
    }

    /** Requests that reach a route handled by m; the join hop does not count toward depth. */
    private void handlerRequests(FMethod m, int depth, int max, Walk w) {
        if (depth > max || m.owner == null) {
            return;
        }
        for (Join.Edge e : lookup.webEdges()) {
            Route r = e.route();
            if (r.handler() != null && lookup.handles(r, m, 0)) {
                Request q = e.request();
                Reach row =
                        new Reach(q.file(), q.line(), q.verb() + " " + q.url(), depth, typeTag(q));
                if (!w.rows.contains(row)) {
                    w.rows.add(row);
                }
            }
        }
    }

    private List<FMethod> methodsOf(String target, List<Route> routes) {
        if (routes.isEmpty()) {
            return lookup.findMethods(target);
        }
        return routes.stream().flatMap(r -> lookup.handlerMethods(r).stream()).toList();
    }

    /** One row per using method: its first line, with {@code xN} when it uses it on N lines. */
    static Reply.Row text(Reach r) {
        String who = r.also().isEmpty() ? r.who() : r.who() + " x" + (r.also().size() + 1);
        return Lookup.row(
                r.file(),
                r.line(),
                who,
                r.depth() > 1 ? "depth " + r.depth() : null,
                r.how(),
                Lookup.also(r.also()));
    }

    /** A row at depth 1 whose enclosing method is walked from the next level. */
    private void seed(Walk w, Site s, String how) {
        w.rows.add(Reach.at(s, 1, how));
        later(w, s.ctx.method);
    }

    private static void later(Walk w, FMethod m) {
        if (m != null && w.seen.add(m)) {
            w.later.add(m);
        }
    }

    private void typeSeeds(FType t, Walk w) {
        w.ofType = true;
        w.frontier.addAll(t.methods);
        for (TypeUse u : lookup.typeUses(List.of(t), t.simple, w.tests)) {
            w.rows.add(Reach.at(u, w.how()));
            later(w, u.ctx().method);
        }
    }

    /** Listeners of a supertype or of a catch-all class that forwards a marker of the event. */
    private void listenerRows(FType t, Walk w) {
        for (SpringListeners.Listener l : lookup.listeners.of(t)) {
            FMethod m = l.method();
            if (!w.seen.contains(m)) {
                w.rows.add(
                        new Reach(Lookup.rel(m.owner.file.path), l.line(), m.display(), 1, null));
            }
        }
    }

    private void walkUp(Walk w, int max) {
        List<FMethod> level = w.frontier;
        for (int depth = 1;
                depth <= max
                        && (!level.isEmpty() || !w.later.isEmpty())
                        && w.rows.size() <= ROW_BUDGET;
                depth++) {
            List<FMethod> next = new ArrayList<>(w.later);
            w.later.clear();
            callerRows(level, depth, max, w, next);
            level = next;
        }
    }

    /**
     * The callers of the level; the first level drops receivers unrelated to an inheriting target.
     */
    private List<Lookup.Hit> directAt(List<FMethod> level, int depth, Walk w) {
        List<Lookup.Hit> hits = w.tests ? lookup.testCallers(level) : lookup.directCallers(level);
        if (depth == 1 && w.ofType) {
            hits = hits.stream().filter(h -> !h.site().unwritten).toList();
        }
        return lookup.narrowed(hits, depth == 1 ? w.named : List.of());
    }

    /** Adds the callers of the level as rows and the walkable ones to next. */
    private void callerRows(List<FMethod> level, int depth, int max, Walk w, List<FMethod> next) {
        for (Lookup.Hit h : directAt(level, depth, w)) {
            boolean sure = Lookup.sure(h.res());
            // an unsure caller past the first level is never walked
            if (!sure && depth > 1) {
                continue;
            }
            w.rows.add(Reach.at(h.site(), depth, w.how()));
            FMethod by = h.site().ctx.method;
            if (by != null && sure) {
                if (w.seen.add(by)) {
                    next.add(by);
                }
                if (depth < max && !w.tests) {
                    routeRows(by, h.site().line, depth + 1, w);
                    handlerRequests(by, depth + 1, max, w);
                }
            }
        }
    }

    /** Functional routes whose handler is by, or whose lambda holds the call at that line. */
    private void routeRows(FMethod by, int line, int depth, Walk w) {
        for (Route r : lookup.index.routes()) {
            if (!r.functional() || !lookup.handles(r, by, line)) {
                continue;
            }
            Reach row =
                    new Reach(
                            Lookup.rel(r.file()), r.line(), r.verb() + " " + r.path(), depth, null);
            if (!w.rows.contains(row)) {
                w.rows.add(row);
            }
        }
    }
}
