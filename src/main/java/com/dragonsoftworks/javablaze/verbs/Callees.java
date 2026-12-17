package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.ReceiverTyping;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.Site;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** {@code callees}: the calls a method makes, as a tree; each method is walked once. */
record Callees(Lookup lookup) {

    private static final int DEPTH = 3;

    /** One call site of a method body: where, what it reaches and how. */
    private record Callee(Site site, ReceiverTyping.Res res, String what) {

        String text() {
            return Lookup.where(site) + " " + what + Lookup.tags(res.how());
        }
    }

    String of(String target) {
        List<FMethod> targets = lookup.findMethods(target);
        if (targets.isEmpty()) {
            return "Not found: " + target;
        }
        StringBuilder out =
                new StringBuilder("Read as: callees " + target + " (method)\n");
        Set<FMethod> seen = new LinkedHashSet<>(targets);
        StringBuilder rows = new StringBuilder();
        int found = walk(targets, 1, seen, rows) + implementations(targets, rows);
        return found == 0
                ? out.toString()
                : out.append("callees (" + found + ")\n").append(rows).toString();
    }

    private int walk(List<FMethod> methods, int depth, Set<FMethod> seen, StringBuilder out) {
        int n = 0;
        for (Callee c : rows(methods)) {
            out.append("  ".repeat(depth)).append(c.text()).append('\n');
            n++;
            // only a sure single target is walked; an ambiguous one is shown, not guessed through
            if (depth < DEPTH
                    && c.res().candidates().size() == 1
                    && seen.add(c.res().candidates().get(0))) {
                n += walk(List.of(c.res().candidates().get(0)), depth + 1, seen, out);
            }
        }
        return n;
    }

    private List<Callee> rows(List<FMethod> methods) {
        Set<FMethod> wanted = new HashSet<>(methods);
        List<Callee> rows = new ArrayList<>();
        // a site outside any method (field initialiser) has a null method: not a row
        lookup.index
                .allSites()
                .filter(s -> wanted.contains(s.ctx.method))
                .forEach(s -> {
                    ReceiverTyping.Res r = lookup.typing.resolve(s);
                    rows.add(new Callee(s, r, what(s, r)));
                });
        rows.sort(
                Comparator.comparing((Callee c) -> c.site().ctx.file.path)
                        .thenComparingInt(c -> c.site().line)
                        .thenComparing(Callee::what));
        return rows;
    }

    private static String what(Site s, ReceiverTyping.Res r) {
        return r.candidates().isEmpty()
                ? s.name + (r.how().isEmpty() ? "" : " (" + r.how() + ")")
                : String.join(", ", r.candidates().stream().map(FMethod::display).toList());
    }

    /** An interface method has no body: its implementations are what runs, listed as rows. */
    private int implementations(List<FMethod> targets, StringBuilder out) {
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
        Lookup.byPosition(impls, m -> m.owner.file.path, m -> m.line)
                .forEach(m ->
                        out.append(
                                Lookup.at(
                                        m.owner.file.path,
                                        m.line,
                                        m.display() + "  [implementation]\n")));
        return impls.size();
    }
}
