package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.web.Join;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TypeUse;
import com.dragonsoftworks.javablaze.model.web.Request;
import com.dragonsoftworks.javablaze.rules.spring.SpringListeners;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** {@code used_by}: what uses a method, route, type or config key, level by level upward. */
record UsedBy(Lookup lookup) {

    static final int DEPTH = 5;
    private static final int ROW_BUDGET = 1200;

    /** One row: where it is, who, how deep, and the tag that says how far it is trusted. */
    private record Reach(String file, int line, String who, int depth, String how) {

        static Reach at(Site s, int depth, String how) {
            return new Reach(Lookup.rel(s.ctx.file.path), s.line, Lookup.who(s.ctx), depth, how);
        }
    }

    /** The rows so far, the methods already walked, and the callers left for the next level. */
    private static final class Walk {
        final List<Reach> rows = new ArrayList<>();
        final Set<FMethod> seen = new HashSet<>();
        final List<FMethod> frontier = new ArrayList<>();
        final List<FMethod> later = new ArrayList<>();
    }

    /** What a target names: a route, methods, types, inherited library calls or a config key. */
    private record Resolved(
            List<Route> routes,
            List<FMethod> methods,
            List<FType> types,
            List<Lookup.Hit> inherited,
            boolean key) {

        boolean none() {
            return routes.isEmpty()
                    && methods.isEmpty()
                    && types.isEmpty()
                    && inherited.isEmpty()
                    && !key;
        }
    }

    private Resolved resolve(String target) {
        List<Route> routes = Grammar.isRoute(target) ? lookup.routesAt(target) : List.of();
        List<FMethod> methods = methodsOf(target, routes);
        boolean plain = methods.isEmpty() && routes.isEmpty();
        List<FType> types = plain ? lookup.findTypes(target) : List.of();
        boolean bare = plain && types.isEmpty();
        List<Lookup.Hit> inherited = bare ? lookup.inheritedHits(target) : List.of();
        boolean key = bare && inherited.isEmpty() && lookup.config.known(target);
        return new Resolved(routes, key ? lookup.accessors(target) : methods, types, inherited, key);
    }

    String of(String target, int depth, int page) {
        int max = Math.max(1, Math.min(depth == 0 ? 1 : depth, DEPTH));
        Resolved r = resolve(target);
        if (r.none()) {
            return "Not found: " + target;
        }
        StringBuilder out = new StringBuilder();
        if (!r.routes().isEmpty()) {
            out.append(lookup.routeTargets(r.routes()));
        } else if (r.types().size() > 1) {
            r.types().forEach(t -> out.append(Lookup.targetRow(t.fqn, t.file.path, t.line)));
        } else if (!r.methods().isEmpty() && !r.key()) {
            out.append(Lookup.methodTargets(target, r.methods()));
        }
        Walk w = new Walk();
        w.frontier.addAll(r.methods());
        r.inherited().forEach(h -> seed(w, h.site(), Lookup.LIBRARY_SUPERTYPE));
        r.types().forEach(t -> typeSeeds(t, w));
        r.types().forEach(t -> listenerRows(t, w));
        w.seen.addAll(w.frontier);
        walkUp(w, max);
        requestRows(r.routes(), w);
        r.methods().forEach(m -> handlerRequests(m, 1, max, w));
        if (r.key()) {
            lookup.config.linesOf(target).forEach(l ->
                    w.rows.add(new Reach(Lookup.rel(l.file()), l.line(), target, 1, null)));
        }
        w.rows.sort(
                Comparator.comparingInt(Reach::depth)
                        .thenComparing(Reach::file)
                        .thenComparingInt(Reach::line)
                        .thenComparing(Reach::who));
        lookup.testCallers(r.methods()).forEach(h -> w.rows.add(Reach.at(h.site(), 1, "test")));
        Reply.section(out, "used_by", w.rows.stream().map(UsedBy::text).toList(), page);
        return out.toString();
    }

    /** Web requests that reach the routes: depth 1, the join hop does not count. */
    private void requestRows(List<Route> routes, Walk w) {
        for (Join.Edge e : lookup.webEdges()) {
            if (routes.contains(e.route())) {
                Request q = e.request();
                w.rows.add(new Reach(q.file(), q.line(), q.verb() + " " + q.url(), 1, null));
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
            if (r.handler() != null && Lookup.handles(r, m, 0)) {
                Request q = e.request();
                Reach row = new Reach(q.file(), q.line(), q.verb() + " " + q.url(), depth, null);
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
        return routes.stream()
                .filter(r -> r.handler() != null)
                .flatMap(r -> lookup.findMethods(r.owner() + "." + r.handler()).stream())
                .toList();
    }

    private static String text(Reach r) {
        return Lookup.row(r.file(), r.line(), r.who(), r.depth() > 1 ? "depth " + r.depth() : null, r.how());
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
        w.frontier.addAll(t.methods);
        for (TypeUse u : lookup.typeUses(List.of(t), t.simple)) {
            w.rows.add(new Reach(Lookup.rel(u.ctx().file.path), u.line(), Lookup.who(u.ctx()), 1, null));
            later(w, u.ctx().method);
        }
    }

    /** Listeners of a supertype or of a catch-all class that forwards a marker of the event. */
    private void listenerRows(FType t, Walk w) {
        for (SpringListeners.Listener l : lookup.listeners.of(t)) {
            FMethod m = l.method();
            if (!w.seen.contains(m)) {
                w.rows.add(
                        new Reach(
                                Lookup.rel(m.owner.file.path), l.line(), m.display(), 1, null));
            }
        }
    }

    private void walkUp(Walk w, int max) {
        List<FMethod> level = w.frontier;
        for (int depth = 1; depth <= max && (!level.isEmpty() || !w.later.isEmpty()) && w.rows.size() <= ROW_BUDGET; depth++) {
            List<FMethod> next = new ArrayList<>(w.later);
            w.later.clear();
            callerRows(level, depth, max, w, next);
            level = next;
        }
    }

    /** Adds the callers of the level as rows and the walkable ones to next. */
    private void callerRows(List<FMethod> level, int depth, int max, Walk w, List<FMethod> next) {
        List<Lookup.Hit> hits;
        try {
            hits = lookup.directCallers(level);
        } catch (RuntimeException e) {
            return;
        }
        for (Lookup.Hit h : hits) {
            boolean sure = Lookup.sure(h.res());
            // an unsure caller past the first level is never walked
            if (!sure && depth > 1) {
                continue;
            }
            w.rows.add(Reach.at(h.site(), depth, Lookup.ambiguous(h.res())));
            FMethod by = h.site().ctx.method;
            if (by != null && sure) {
                if (w.seen.add(by)) {
                    next.add(by);
                }
                if (depth < max) {
                    routeRows(by, h.site().line, depth + 1, w);
                    handlerRequests(by, depth + 1, max, w);
                }
            }
        }
    }

    /** Functional routes whose handler is by, or whose lambda holds the call at that line. */
    private void routeRows(FMethod by, int line, int depth, Walk w) {
        for (Route r : lookup.index.routes()) {
            if (!r.functional() || !Lookup.handles(r, by, line)) {
                continue;
            }
            Reach row = new Reach(Lookup.rel(r.file()), r.line(), r.verb() + " " + r.path(), depth, null);
            if (!w.rows.contains(row)) {
                w.rows.add(row);
            }
        }
    }
}
