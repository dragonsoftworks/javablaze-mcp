package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.ReceiverTyping;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.Site;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** {@code calls}: what a method or a route's handler calls; each method is walked once. */
record Calls(Lookup lookup) {

    static final int DEPTH = 3;

    /** One call site of a method body: where, what it reaches and how. */
    private record Called(Site site, ReceiverTyping.Res res, String what) {}

    /** A distinct called: its first cite, its depth and how often it is called. */
    private record Row(Called first, int depth, int count) {

        String text() {
            return Lookup.row(
                    first.site(),
                    first.what() + (count > 1 ? " x" + count : ""),
                    depth > 1 ? "depth " + depth : null,
                    Lookup.ambiguous(first.res()));
        }
    }

    String of(String target, int depth, int page) {
        int max = Math.max(1, Math.min(depth == 0 ? DEPTH : depth, DEPTH));
        List<Route> routes = Grammar.isRoute(target) ? lookup.routesAt(target) : List.of();
        if (routes.isEmpty() && lookup.findMethods(target).isEmpty()) {
            // a request site: the join hop to its route handler does not count toward depth
            routes = lookup.requestRoutes(target);
        }
        List<FMethod> targets =
                routes.isEmpty()
                        ? lookup.findMethods(target)
                        : routes.stream()
                                .filter(r -> r.handler() != null)
                                .flatMap(r -> lookup.findMethods(r.owner() + "." + r.handler()).stream())
                                .toList();
        if (targets.isEmpty()) {
            return "Not found: " + target;
        }
        StringBuilder out = new StringBuilder();
        if (routes.isEmpty()) {
            out.append(Lookup.methodTargets(target, targets));
        } else {
            out.append(lookup.routeTargets(routes));
        }
        Map<String, Row> rows = new LinkedHashMap<>();
        walk(targets, max, rows);
        List<String> texts = new ArrayList<>(rows.values().stream().map(Row::text).toList());
        texts.addAll(implementations(targets));
        Reply.section(out, "calls", texts, page);
        return out.toString();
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
                            c.what(),
                            new Row(c, depth, 1),
                            (old, one) -> new Row(old.first(), old.depth(), old.count() + 1));
                    walkOn(c, seen, next);
                }
            }
            level = next;
        }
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
