package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.ReceiverTyping;
import com.dragonsoftworks.javablaze.index.web.Join;
import com.dragonsoftworks.javablaze.index.web.ts.Symbols;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.web.Request;
import com.dragonsoftworks.javablaze.model.web.WebCall;
import com.dragonsoftworks.javablaze.model.web.WebSymbol;
import com.dragonsoftworks.javablaze.rules.MapStruct;
import com.dragonsoftworks.javablaze.rules.MapStructCalls;
import com.dragonsoftworks.javablaze.rules.support.Names;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

/** {@code calls}: what a method or a route's handler calls; each method is walked once. */
record Calls(Lookup lookup) {

    static final int DEPTH = 3;

    /** One call site of a method body: where, what it reaches and how. */
    private record Called(Site site, ReceiverTyping.Res res, String what, String tag) {}

    /** A distinct called: its first cite, its depth and the lines that call it. */
    private record Callee(Called first, int depth, List<Integer> lines) {

        Reply.Row text() {
            int count = lines.size();
            List<Integer> also = lines.stream().filter(l -> l != first.site().line).toList();
            return Lookup.row(
                    first.site(),
                    first.what() + (count > 1 ? " x" + count : ""),
                    depth > 1 ? "depth " + depth : null,
                    first.tag(),
                    Lookup.also(also));
        }
    }

    String of(String target, int depth, int page) {
        int max = Math.max(1, Math.min(depth == 0 ? DEPTH : depth, DEPTH));
        List<WebSymbol> web = Grammar.isRoute(target) ? List.of() : lookup.webSymbols(target);
        if (!web.isEmpty() && !lookup.inJava(target)) {
            return webCalls("calls", web, max, page);
        }
        String java = javaCalls(target, max, page);
        // a name both sides have: the web code has a section of its own when it calls anything
        List<WebSymbol> written =
                web.stream().filter(d -> !lookup.index.symbols().generated(d)).toList();
        String more = written.isEmpty() ? "" : webCalls("web calls", written, max, page);
        return more.contains("web calls (0)") ? java : java + more;
    }

    private String javaCalls(String target, int max, int page) {
        List<Route> routes = routesOf(target);
        Function<String, List<FType>> named = typesNamed(target, routes);
        List<FType> types = typesOf(target, routes, named);
        List<FMethod> targets = targetsOf(target, routes, types, named);
        if (targets.isEmpty() && !routes.isEmpty() && types.isEmpty()) {
            // a resolved route without a handler method (a lambda) calls nothing
            StringBuilder row = new StringBuilder(lookup.routeTargets(routes));
            Reply.sectionOrZero(row, "calls", List.of(), page);
            return row.toString();
        }
        if (targets.isEmpty()) {
            return types.isEmpty() ? membersOf(target, routes, named, page) : typeRows(types);
        }
        StringBuilder out = new StringBuilder();
        if (types.isEmpty()) {
            out.append(
                    routes.isEmpty()
                            ? Lookup.methodTargets(target, targets)
                            : lookup.routeTargets(routes));
        } else {
            types.forEach(t -> out.append(Lookup.targetRow(t.fqn, t.file.path, t.line)));
        }
        Map<String, Callee> rows = new LinkedHashMap<>();
        walk(targets, max, rows);
        // what runs stands before what it calls, which may fill pages
        List<Reply.Row> texts = new ArrayList<>(implementations(targets));
        rows.values().stream().map(Callee::text).forEach(texts::add);
        Reply.sectionOrZero(out, "calls", texts, page);
        return out.toString();
    }

    private List<Route> routesOf(String target) {
        List<Route> routes = Grammar.isRoute(target) ? lookup.routesAt(target) : List.of();
        if (routes.isEmpty() && lookup.findMethods(target).isEmpty()) {
            // a request site: the join hop to its route handler does not count toward depth
            routes = lookup.requestRoutes(target);
        }
        return routes;
    }

    /** The test types only for a name main code does not have, parameters aside. */
    private Function<String, List<FType>> typesNamed(String target, List<Route> routes) {
        boolean main = !routes.isEmpty() || lookup.inJava(target) || lookup.inMain(target);
        return main ? lookup::findTypes : lookup::findTestTypes;
    }

    private List<FType> typesOf(
            String target, List<Route> routes, Function<String, List<FType>> named) {
        if (routes.isEmpty() && lookup.findMethods(target, named).isEmpty()) {
            // a type is what its methods call
            return named.apply(target);
        }
        return List.of();
    }

    private List<FMethod> targetsOf(
            String target,
            List<Route> routes,
            List<FType> types,
            Function<String, List<FType>> named) {
        if (!types.isEmpty()) {
            return types.stream()
                    .flatMap(t -> t.methods.stream())
                    .filter(m -> !m.implicit)
                    .toList();
        }
        if (routes.isEmpty()) {
            return lookup.findMethods(target, named);
        }
        return routes.stream().flatMap(r -> lookup.handlerMethods(r).stream()).toList();
    }

    private static String typeRows(List<FType> types) {
        return types.stream()
                .map(t -> Lookup.targetRow(t.fqn, t.file.path, t.line))
                .collect(Collectors.joining());
    }

    /** A field or constant has no callees: only what it is, and where; else not found. */
    private String membersOf(
            String target, List<Route> routes, Function<String, List<FType>> named, int page) {
        List<Lookup.Member> members =
                routes.isEmpty() ? lookup.findMembers(target, named) : List.of();
        if (members.isEmpty()) {
            return lookup.notFound(target);
        }
        StringBuilder row = new StringBuilder();
        members.forEach(m ->
                row.append(Lookup.targetRow(m.display(), m.owner().file.path, m.member().line())));
        Reply.sectionOrZero(row, "calls", List.of(), page);
        return row.toString();
    }

    /**
     * Level by level: a called is listed once; a sure single target is walked on, and a target
     * without a body walks on into its implementations.
     */
    private void walk(List<FMethod> targets, int max, Map<String, Callee> rows) {
        Set<FMethod> seen = new LinkedHashSet<>();
        List<FMethod> level = startingLevel(targets, seen);
        for (int depth = 1; depth <= max && !level.isEmpty(); depth++) {
            List<FMethod> next = new ArrayList<>();
            for (Called c : calls(level)) {
                // a called outside the sources has nothing to say
                if (!c.res().candidates().isEmpty()) {
                    rows.merge(
                            rowKey(depth, c.what()),
                            new Callee(c, depth, List.of(c.site().line)),
                            Calls::mergeRows);
                    walkOn(c, seen, next, depth, rows);
                }
            }
            level = next;
        }
    }

    /** The bodies to walk first: the targets, and the overrides of those without a body. */
    private List<FMethod> startingLevel(List<FMethod> targets, Set<FMethod> seen) {
        List<FMethod> level = new ArrayList<>();
        for (FMethod t : targets) {
            for (FMethod m : lookup.typing.runs(null, t)) {
                if (seen.add(m)) {
                    level.add(m);
                }
            }
            // a mapper's generated implementation calls its helpers and callbacks
            if (t.isAbstract && t.owner != null && MapStruct.mapper(t.owner) && seen.add(t)) {
                level.add(t);
            }
        }
        return level;
    }

    /** What web code calls: its own declarations, and the routes its requests reach. */
    private String webCalls(String title, List<WebSymbol> targets, int max, int page) {
        Symbols symbols = lookup.index.symbols();
        StringBuilder out = new StringBuilder();
        if (targets.size() > 1 || !"calls".equals(title)) {
            targets.forEach(d -> out.append(Lookup.targetRow(d.name(), d.file(), d.line())));
        }
        List<WebCall> found = new ArrayList<>();
        Set<String> sent = new HashSet<>();
        symbols.entered(targets, max)
                .forEach((span, depth) -> {
                    for (Join.Edge e : lookup.webEdges()) {
                        Request q = e.request();
                        if (q.file().equals(span.file())
                                && span.first() <= q.line()
                                && q.line() <= span.last()) {
                            String to = routeText(e.route());
                            found.add(new WebCall(q.file(), q.line(), to, depth, false));
                            sent.add(q.file() + ":" + q.line());
                        }
                    }
                });
        // the route stands for the call of the generated client that sends it
        symbols.calls(targets, max).stream()
                .filter(c -> !(c.generated() && sent.contains(c.file() + ":" + c.line())))
                .forEach(found::add);
        Reply.sectionOrZero(out, title, webRows(found), page);
        return out.toString();
    }

    private String routeText(Route r) {
        String handler = "";
        if (r.handler() != null) {
            String written = Names.simple(r.owner()) + "." + r.handler();
            handler = " -> " + (r.recv() == null ? written : lookup.handlerText(r));
        }
        return r.verb() + " " + r.path() + handler;
    }

    private static String rowKey(int depth, String what) {
        return depth + "|" + what;
    }

    /** One row per callee: its first call, and the other lines of that file that call it. */
    private static List<Reply.Row> webRows(List<WebCall> found) {
        found.sort(
                Comparator.comparingInt(WebCall::depth)
                        .thenComparing(WebCall::file)
                        .thenComparingInt(WebCall::line)
                        .thenComparing(WebCall::callee));
        Map<String, WebCall> first = new LinkedHashMap<>();
        Map<String, SortedSet<Integer>> lines = new HashMap<>();
        for (WebCall c : found) {
            String key = rowKey(c.depth(), c.callee());
            WebCall one = first.computeIfAbsent(key, k -> c);
            if (one.file().equals(c.file())) {
                lines.computeIfAbsent(key, k -> new TreeSet<>()).add(c.line());
            }
        }
        List<Reply.Row> rows = new ArrayList<>();
        first.forEach((key, c) -> {
            List<Integer> also = lines.get(key).stream().filter(l -> l != c.line()).toList();
            rows.add(
                    Lookup.row(
                            c.file(),
                            c.line(),
                            c.callee() + (also.isEmpty() ? "" : " x" + (also.size() + 1)),
                            c.depth() > 1 ? "depth " + c.depth() : null,
                            Lookup.also(also)));
        });
        return rows;
    }

    private static Callee mergeRows(Callee old, Callee one) {
        if (old.depth() != one.depth()
                || !old.first().site().ctx.file.path.equals(one.first().site().ctx.file.path)) {
            return old;
        }
        SortedSet<Integer> lines = new TreeSet<>(old.lines());
        lines.addAll(one.lines());
        return new Callee(old.first(), old.depth(), List.copyOf(lines));
    }

    private void walkOn(
            Called c, Set<FMethod> seen, List<FMethod> next, int depth, Map<String, Callee> rows) {
        if (!Lookup.sure(c.res())) {
            return;
        }
        FMethod called = c.res().candidates().get(0);
        for (FMethod m : lookup.typing.runs(c.site(), called)) {
            if (m != called) {
                addImplementationRow(rows, depth, m);
            }
            if (seen.add(m)) {
                next.add(m);
            }
        }
    }

    /** A no-body call runs its implementation: list it at the call's depth, once. */
    private static void addImplementationRow(
            Map<String, Callee> rows, int depth, FMethod implementation) {
        String key = depth + "|dispatch|" + implementation.display();
        if (rows.containsKey(key)) {
            return;
        }
        Site site = new Site();
        site.ctx = implementation.ctx;
        site.line = implementation.line;
        site.name = implementation.name;
        Called called =
                new Called(
                        site,
                        new ReceiverTyping.Res(List.of(implementation), "dispatch"),
                        implementation.display(),
                        null);
        rows.put(key, new Callee(called, depth, List.of(implementation.line)));
    }

    private List<Called> calls(List<FMethod> methods) {
        List<Called> rows = new ArrayList<>();
        for (FMethod m : new LinkedHashSet<>(methods)) {
            for (Site s : lookup.sitesOf(m)) {
                ReceiverTyping.Res r = lookup.typing.resolve(s);
                rows.add(new Called(s, r, what(s, r), null));
            }
            rows.addAll(mapStructCalls(m));
        }
        rows.sort(
                Comparator.comparing((Called c) -> c.site().ctx.file.path)
                        .thenComparingInt(c -> c.site().line)
                        .thenComparing(Called::what));
        return rows;
    }

    /** The helpers MapStruct calls from an abstract mapping method, with a by-name tag. */
    private List<Called> mapStructCalls(FMethod method) {
        if (!method.isAbstract || method.owner == null || !MapStruct.mapper(method.owner)) {
            return List.of();
        }
        List<Called> out = new ArrayList<>();
        Set<FMethod> seen = new HashSet<>();
        for (MapStructCalls.Call call :
                MapStructCalls.calls(lookup.typing.bean(method.owner), lookup.typing)) {
            if (call.caller() != method || !seen.add(call.callee())) {
                continue;
            }
            Site site = new Site();
            site.ctx = method.ctx;
            site.line = method.line;
            site.name = call.callee().name;
            out.add(
                    new Called(
                            site,
                            new ReceiverTyping.Res(List.of(call.callee()), NamedUses.TAG),
                            call.callee().display(),
                            NamedUses.TAG));
        }
        return out;
    }

    /** Whether the arguments leave open which overload a call takes. */
    private boolean open(Site s, FMethod called) {
        ReceiverTyping.Bound bound = lookup.typing.bindOverload(s, called, List.of(called));
        boolean told = s.methodRef && lookup.typing.hasReferenceArgs(s);
        return !told && s.ctx.method != called && !bound.binds() && bound.tag() == null;
    }

    private String what(Site s, ReceiverTyping.Res r) {
        if (r.candidates().size() == 1) {
            FMethod called = r.candidates().get(0);
            return called.display() + (open(s, called) ? " or another overload" : "");
        }
        return String.join(", ", r.candidates().stream().map(FMethod::display).toList());
    }

    /** A method without a body: its implementations are what runs, listed as rows. */
    private List<Reply.Row> implementations(List<FMethod> targets) {
        return lookup.typing.implementations(targets).stream()
                .map(m -> Lookup.row(m.owner.file.path, m.line, m.display()))
                .toList();
    }
}
