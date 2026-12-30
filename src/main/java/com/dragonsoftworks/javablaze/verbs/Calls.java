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
import java.util.stream.Collectors;

/** {@code calls}: what a method or a route's handler calls; each method is walked once. */
record Calls(Lookup lookup) {

    static final int DEPTH = 3;

    /** One call site of a method body: where, what it reaches and how. */
    private record Called(Site site, ReceiverTyping.Res res, String what) {}

    /** A distinct called: its first cite, its depth and the lines that call it. */
    private record Row(Called first, int depth, List<Integer> lines) {

        String text() {
            int count = lines.size();
            List<Integer> also = lines.stream().filter(l -> l != first.site().line).toList();
            return Lookup.row(
                    first.site(),
                    first.what() + (count > 1 ? " x" + count : ""),
                    depth > 1 ? "depth " + depth : null,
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
        List<FType> types = typesOf(target, routes);
        List<FMethod> targets = targetsOf(target, routes, types);
        if (targets.isEmpty() && !routes.isEmpty() && types.isEmpty()) {
            // a resolved route without a handler method (a lambda) calls nothing
            StringBuilder row = new StringBuilder(lookup.routeTargets(routes));
            Reply.sectionOrZero(row, "calls", List.of(), page);
            return row.toString();
        }
        if (targets.isEmpty()) {
            return types.isEmpty() ? membersOf(target, routes, page) : typeRows(types);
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
        Map<String, Row> rows = new LinkedHashMap<>();
        walk(targets, max, rows);
        List<String> texts = new ArrayList<>(rows.values().stream().map(Row::text).toList());
        texts.addAll(implementations(targets));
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

    private List<FType> typesOf(String target, List<Route> routes) {
        if (routes.isEmpty() && lookup.findMethods(target).isEmpty()) {
            // a type is what its methods call
            return lookup.findTypes(target);
        }
        return List.of();
    }

    private List<FMethod> targetsOf(String target, List<Route> routes, List<FType> types) {
        if (!types.isEmpty()) {
            return types.stream()
                    .flatMap(t -> t.methods.stream())
                    .filter(m -> !m.implicit)
                    .toList();
        }
        if (routes.isEmpty()) {
            return lookup.findMethods(target);
        }
        return routes.stream()
                .filter(r -> r.handler() != null)
                .flatMap(r -> lookup.findMethods(r.owner() + "." + r.handler()).stream())
                .toList();
    }

    private static String typeRows(List<FType> types) {
        return types.stream()
                .map(t -> Lookup.targetRow(t.fqn, t.file.path, t.line))
                .collect(Collectors.joining());
    }

    /** A field or constant has no callees: only what it is, and where; else not found. */
    private String membersOf(String target, List<Route> routes, int page) {
        List<Lookup.Member> members = routes.isEmpty() ? lookup.findMembers(target) : List.of();
        if (members.isEmpty()) {
            return lookup.notFound(target);
        }
        StringBuilder row = new StringBuilder();
        members.forEach(m ->
                row.append(Lookup.targetRow(m.display(), m.owner().file.path, m.member().line())));
        Reply.sectionOrZero(row, "calls", List.of(), page);
        return row.toString();
    }

    /** Level by level: a called is listed once; only a sure single target is walked on. */
    private void walk(List<FMethod> targets, int max, Map<String, Row> rows) {
        Set<FMethod> seen = new LinkedHashSet<>(targets);
        List<FMethod> level = targets;
        for (int depth = 1; depth <= max && !level.isEmpty(); depth++) {
            List<FMethod> next = new ArrayList<>();
            for (Called c : calls(level)) {
                // a called outside the sources has nothing to say
                if (!c.res().candidates().isEmpty()) {
                    rows.merge(
                            c.what(), new Row(c, depth, List.of(c.site().line)), Calls::mergeRows);
                    walkOn(c, seen, next);
                }
            }
            level = next;
        }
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
                            Route r = e.route();
                            String to =
                                    r.verb()
                                            + " "
                                            + r.path()
                                            + (r.handler() == null
                                                    ? ""
                                                    : " -> "
                                                            + Names.simple(r.owner())
                                                            + "."
                                                            + r.handler());
                            found.add(new WebCall(q.file(), q.line(), to, depth, false));
                            sent.add(q.file() + ":" + q.line());
                        }
                    }
                });
        // the route stands for the call of the generated client that sends it
        symbols.calls(targets, max).stream()
                .filter(c -> !(c.generated() && sent.contains(c.file() + ":" + c.line())))
                .forEach(found::add);
        found.sort(
                Comparator.comparingInt(WebCall::depth)
                        .thenComparing(WebCall::file)
                        .thenComparingInt(WebCall::line)
                        .thenComparing(WebCall::callee));
        Map<String, WebCall> first = new LinkedHashMap<>();
        Map<String, SortedSet<Integer>> lines = new HashMap<>();
        for (WebCall c : found) {
            WebCall one = first.computeIfAbsent(c.callee(), k -> c);
            if (one.file().equals(c.file())) {
                lines.computeIfAbsent(c.callee(), k -> new TreeSet<>()).add(c.line());
            }
        }
        List<String> rows = new ArrayList<>();
        first.forEach((callee, c) -> {
            List<Integer> also = lines.get(callee).stream().filter(l -> l != c.line()).toList();
            rows.add(
                    Lookup.row(
                            c.file(),
                            c.line(),
                            callee + (also.isEmpty() ? "" : " x" + (also.size() + 1)),
                            c.depth() > 1 ? "depth " + c.depth() : null,
                            Lookup.also(also)));
        });
        Reply.sectionOrZero(out, title, rows, page);
        return out.toString();
    }

    private static Row mergeRows(Row old, Row one) {
        if (!old.first().site().ctx.file.path.equals(one.first().site().ctx.file.path)) {
            return old;
        }
        SortedSet<Integer> lines = new TreeSet<>(old.lines());
        lines.addAll(one.lines());
        return new Row(old.first(), old.depth(), List.copyOf(lines));
    }

    private static void walkOn(Called c, Set<FMethod> seen, List<FMethod> next) {
        if (c.res().candidates().size() == 1 && seen.add(c.res().candidates().get(0))) {
            next.add(c.res().candidates().get(0));
        }
    }

    private List<Called> calls(List<FMethod> methods) {
        Set<FMethod> wanted = new HashSet<>(methods);
        List<Called> rows = new ArrayList<>();
        // a site outside any method (field initialiser) has a null method: not a row
        lookup.index
                .allSites()
                .filter(s -> wanted.contains(s.ctx.method))
                .forEach(s -> {
                    ReceiverTyping.Res r = lookup.typing.resolve(s);
                    rows.add(new Called(s, r, what(r)));
                });
        rows.sort(
                Comparator.comparing((Called c) -> c.site().ctx.file.path)
                        .thenComparingInt(c -> c.site().line)
                        .thenComparing(Called::what));
        return rows;
    }

    private static String what(ReceiverTyping.Res r) {
        return String.join(", ", r.candidates().stream().map(FMethod::display).toList());
    }

    /** An interface method has no body: its implementations are what runs, listed as rows. */
    private List<String> implementations(List<FMethod> targets) {
        List<FMethod> impls = new ArrayList<>();
        for (FMethod t : targets) {
            if (!t.owner.isInterface) {
                continue;
            }
            for (FMethod m : lookup.index.methods(t.name)) {
                if (m != t && !impls.contains(m) && lookup.typing.reaches(m, t)) {
                    impls.add(m);
                }
            }
        }
        return Lookup.byPosition(impls, m -> m.owner.file.path, m -> m.line).stream()
                .map(m -> Lookup.row(m.owner.file.path, m.line, m.display()))
                .toList();
    }
}
