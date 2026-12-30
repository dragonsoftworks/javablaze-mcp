package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.web.WebSymbol;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The section that ends a reply with the tests reaching what it names: one row per test class or
 * spec file, the fewest steps first, then by path.
 */
record Tests(Lookup lookup) {

    /** Test classes one reply names. */
    private static final int CLASSES = 5;

    /**
     * What tests are looked for.
     *
     * @param routes the routes named
     * @param methods the Java methods named
     * @param types the Java types named
     * @param members the Java fields and constants named
     * @param named the types a first call must be made on, for a method they only inherit
     * @param users main methods that already use the target
     * @param onward whether the methods that read the members are walked up from
     * @param web the TypeScript declarations named
     */
    record Target(
            List<Route> routes,
            List<FMethod> methods,
            List<FType> types,
            List<Lookup.Member> members,
            List<FType> named,
            List<FMethod> users,
            boolean onward,
            List<WebSymbol> web) {}

    /**
     * One way a test reaches the target.
     *
     * @param method the test method; null for a spec file, which is named by its path alone
     * @param via the step nearest the test; null when the test uses the target itself
     */
    record Found(String file, String name, String method, int line, int steps, String via) {}

    /**
     * Appends the section: the nearest classes, on the pages after the first the rest.
     *
     * @param shown the files whose test rows the reply already has: counted, not named again
     * @param page the page asked for; 0 for a reply without pages
     */
    void section(StringBuilder out, Target target, Set<String> shown, int page) {
        List<List<Found>> all = classes(List.of(target));
        List<List<Found>> unseen =
                all.stream().filter(r -> !shown.contains(Lookup.rel(r.get(0).file()))).toList();
        int from = page > 1 ? CLASSES + (page - 2) * Reply.CAP : 0;
        int to = Math.min(unseen.size(), page > 1 ? from + Reply.CAP : CLASSES);
        if (page > 1 && from >= to) {
            return;
        }
        out.append("tests (").append(all.size()).append(")\n");
        int above = all.size() - unseen.size();
        if (page <= 1 && above > 0) {
            out.append("  ").append(above).append(" in the [test] rows\n");
        }
        unseen.subList(from, to).forEach(r -> out.append(row(r)));
        if (to < unseen.size()) {
            String rest = page == 0 ? "used_by" : "page " + (Math.max(page, 1) + 1);
            out.append(more(unseen.size() - to)).append(" (").append(rest).append(")\n");
        }
    }

    /**
     * One row per test class that uses any of the targets itself, up to a limit; classes that reach
     * them through other code only fill up a short list. The rest are counted.
     */
    void nearest(StringBuilder out, List<Target> targets, int limit) {
        List<List<Found>> all = classes(targets);
        long direct = all.stream().filter(r -> r.get(0).via() == null).count();
        long shown = Math.min(all.size(), Math.max(CLASSES, Math.min(direct, limit)));
        all.stream().limit(shown).forEach(r -> out.append(row(r)));
        if (all.size() > shown) {
            out.append(more(all.size() - (int) shown)).append('\n');
        }
    }

    /** The tests to run for several targets, those that changed themselves first. */
    void toRun(StringBuilder out, List<Found> changed, List<Target> targets, int page) {
        List<List<Found>> all = classes(changed, targets);
        int from = Math.min(all.size(), (page - 1) * Reply.CAP);
        int to = Math.min(all.size(), from + Reply.CAP);
        if (page > 1 && from == to) {
            return;
        }
        out.append("tests to run (").append(all.size()).append(")\n");
        all.subList(from, to).forEach(r -> out.append(row(r)));
        if (to < all.size()) {
            out.append(more(all.size() - to)).append(" (page ").append(page + 1).append(")\n");
        }
    }

    private static String more(int left) {
        return "  +" + left + " more";
    }

    /** The ways each test class reaches any of the targets, the nearest class and way first. */
    private List<List<Found>> classes(List<Target> targets) {
        return classes(List.of(), targets);
    }

    private List<List<Found>> classes(List<Found> known, List<Target> targets) {
        List<Found> found = new ArrayList<>(known);
        for (Target target : targets) {
            found.addAll(new JavaTests(lookup).of(target));
            found.addAll(new WebTests(lookup).of(target.web()));
        }
        Comparator<Found> nearest =
                Comparator.comparingInt(Found::steps)
                        .thenComparing(Found::file)
                        .thenComparingInt(Found::line);
        found.sort(nearest);
        Map<String, List<Found>> rows = new LinkedHashMap<>();
        found.forEach(f ->
                rows.computeIfAbsent(f.file() + " " + f.name(), k -> new ArrayList<>()).add(f));
        return List.copyOf(rows.values());
    }

    /** One test class: its nearest test method, the count of the others and the way there. */
    private static String row(List<Found> ways) {
        Found first = ways.get(0);
        String path = Lookup.rel(first.file());
        StringBuilder row = new StringBuilder("  ");
        row.append(path).append(':').append(first.line());
        if (first.method() != null) {
            row.append("  ");
            // the file names its own class
            if (!path.endsWith("/" + first.name() + ".java")) {
                row.append(first.name()).append('.');
            }
            row.append(first.method());
            long others = ways.stream().map(Found::method).distinct().count() - 1;
            if (others > 0) {
                row.append(", +").append(others);
            }
        }
        if (first.via() != null) {
            row.append("  [through ").append(first.via()).append(']');
        }
        return row.append('\n').toString();
    }
}
