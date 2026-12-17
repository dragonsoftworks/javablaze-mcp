package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TypeUse;
import com.dragonsoftworks.javablaze.rules.spring.SpringListeners;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** {@code impact}: what a change reaches, level by level upward, then the tests that call it. */
record Impact(Lookup lookup) {

    private static final int DEPTH = 5;
    private static final int ROW_BUDGET = 1200;

    /** One impact row: where it is, who, how deep. */
    private record Reach(String file, int line, String who, int depth, String how) {

        static Reach at(Site s, int depth, String how) {
            return new Reach(Lookup.rel(s.ctx.file.path), s.line, Lookup.who(s.ctx), depth, how);
        }
    }

    /** The rows so far, the methods already walked and the callers left unwalked. */
    private static final class Walk {
        final List<Reach> rows = new ArrayList<>();
        final Set<FMethod> seen = new HashSet<>();
        final List<FMethod> frontier = new ArrayList<>();
        int hidden;
        final Guard guard = new Guard();
    }

    String of(String target, int page) {
        List<FMethod> methods = lookup.findMethods(target);
        List<FType> types = methods.isEmpty() ? lookup.findTypes(target) : List.of();
        List<Lookup.Hit> inherited = methods.isEmpty() ? lookup.inheritedHits(target) : List.of();
        if (methods.isEmpty() && types.isEmpty() && inherited.isEmpty()) {
            return "Not found: " + target;
        }
        Walk w = new Walk();
        w.frontier.addAll(methods);
        inherited.forEach(h -> seed(w, h.site(), Lookup.LIBRARY_SUPERTYPE));
        types.forEach(t -> typeSeeds(t, w));
        types.forEach(t -> listenerRows(t, w));
        w.seen.addAll(w.frontier);
        walkUp(w);
        w.rows.sort(
                Comparator.comparingInt(Reach::depth)
                        .thenComparing(Reach::file)
                        .thenComparingInt(Reach::line)
                        .thenComparing(Reach::who));
        int production = w.rows.size();
        lookup.testCallers(methods).forEach(h -> w.rows.add(Reach.at(h.site(), 1, "test")));
        StringBuilder out = new StringBuilder("Read as: impact " + target + "\naffected:\n");
        Reply.paged(out, w.rows.stream().map(Impact::text).toList(), page);
        if (w.hidden > 0) {
            out.append("  (+" + w.hidden + " ambiguous by-name callers not walked)\n");
        }
        return out.append(w.guard.close(Reply.found(production))).toString();
    }

    private static String text(Reach r) {
        return "  "
                + r.file()
                + ":"
                + r.line()
                + " affects "
                + r.who()
                + "  [depth "
                + r.depth()
                + "; "
                + r.how()
                + "]";
    }

    /** A row at depth 1 whose enclosing method joins the frontier. */
    private void seed(Walk w, Site s, String how) {
        w.rows.add(Reach.at(s, 1, how));
        FMethod by = s.ctx.method;
        if (by != null && w.seen.add(by)) {
            w.frontier.add(by);
        }
    }

    private void typeSeeds(FType t, Walk w) {
        w.frontier.addAll(t.methods);
        for (TypeUse u : lookup.typeUses(List.of(t), t.simple)) {
            w.rows.add(
                    new Reach(
                            Lookup.rel(u.ctx().file.path),
                            u.line(),
                            Lookup.who(u.ctx()),
                            1,
                            "by name; uses " + t.simple));
            if (u.ctx().method != null && w.seen.add(u.ctx().method)) {
                w.frontier.add(u.ctx().method);
            }
        }
    }

    /** Listeners of a supertype or of a catch-all class that forwards a marker of the event. */
    private void listenerRows(FType t, Walk w) {
        for (SpringListeners.Listener l : lookup.listeners.of(t)) {
            FMethod m = l.method();
            if (!w.seen.contains(m)) {
                w.rows.add(
                        new Reach(Lookup.rel(m.owner.file.path), m.line, m.display(), 1, l.how()));
            }
        }
    }

    private void walkUp(Walk w) {
        List<FMethod> level = w.frontier;
        for (int depth = 1;
                depth <= DEPTH && !level.isEmpty() && w.rows.size() <= ROW_BUDGET;
                depth++) {
            List<FMethod> next = new ArrayList<>();
            for (FMethod m : level) {
                callerRows(m, depth, w, next);
            }
            level = next;
        }
    }

    /** Adds the callers of m as rows and the walkable ones to next. */
    private void callerRows(FMethod m, int depth, Walk w, List<FMethod> next) {
        List<Lookup.Hit> hits;
        try {
            hits = lookup.directCallers(List.of(m));
        } catch (RuntimeException e) {
            w.guard.fail();
            return;
        }
        for (Lookup.Hit h : hits) {
            boolean sure = Lookup.sure(h.res());
            // an unsure caller past the first level is counted, never walked
            if (!sure && depth > 1) {
                w.hidden++;
                continue;
            }
            String how = h.tag() == null ? h.res().how() : h.res().how() + "; " + h.tag();
            w.rows.add(Reach.at(h.site(), depth, how));
            FMethod by = h.site().ctx.method;
            if (by != null && sure) {
                if (w.seen.add(by)) {
                    next.add(by);
                }
                routeRows(by, h.site().line, depth + 1, w);
            }
        }
    }

    /** Functional routes whose handler is by, or whose lambda holds the call at that line. */
    private void routeRows(FMethod by, int line, int depth, Walk w) {
        for (Route r : lookup.index.routes()) {
            if (!r.functional() || !Lookup.handles(r, by, line)) {
                continue;
            }
            Reach row =
                    new Reach(
                            Lookup.rel(r.file()),
                            r.line(),
                            r.verb() + " " + r.path(),
                            depth,
                            "functional route");
            if (!w.rows.contains(row)) {
                w.rows.add(row);
            }
        }
    }
}
