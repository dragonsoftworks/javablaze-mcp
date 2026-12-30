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

/**
 * The tests that reach what a question names: one row per test class or spec file, the fewest steps
 * first, then by path.
 */
record Tests(Lookup lookup) {

    /** Test classes one page lists. */
    private static final int CLASSES = 20;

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
     * @param file the file the test method is written in
     * @param name the class that runs the test
     * @param method the test method; null for a spec file, which is named by its path alone
     * @param run the file of the class that runs the test
     * @param via the step nearest the test; null when the test uses the target itself
     */
    record Found(
            String file, String name, String method, int line, int steps, String via, String run) {

        /** A row whose test runs from the file it stands in. */
        Found(String file, String name, String method, int line, int steps, String via) {
            this(file, name, method, line, steps, via, file);
        }
    }

    /**
     * Ends a reply with how many test classes reach its target, and the question that lists them.
     */
    void count(StringBuilder out, Target target, String asked) {
        int count = classes(List.of(target), List.of()).size();
        out.append("tests (").append(count).append(')');
        if (count > 0) {
            out.append(": ask `tests ").append(asked).append('`');
        }
        out.append('\n');
    }

    /** Appends the test classes of a page, the nearest first, and the commands that run them. */
    void list(StringBuilder out, List<Target> targets, List<Found> own, int page, TestRun run) {
        List<List<Found>> all = classes(targets, own);
        int from = Math.min(all.size(), (page - 1) * CLASSES);
        int to = Math.min(all.size(), from + CLASSES);
        List<List<Found>> shown = all.subList(from, to);
        out.append("tests (").append(all.size()).append(")\n");
        shown.forEach(r -> out.append(row(r)));
        if (to < all.size()) {
            out.append("  +").append(all.size() - to);
            out.append(" more (page ").append(page + 1).append(")\n");
        } else if (page > 1 && from == to && !all.isEmpty()) {
            out.append("  page ")
                    .append(page)
                    .append(" is past the end (")
                    .append(all.size())
                    .append(" tests)\n");
        }
        run.of(shown.stream().map(r -> Lookup.rel(r.get(0).run())).distinct().toList())
                .forEach(r -> out.append("run  ").append(r).append('\n'));
    }

    /** The ways each test class reaches any of the targets, the nearest class and way first. */
    private List<List<Found>> classes(List<Target> targets, List<Found> own) {
        List<Found> found = new ArrayList<>(own);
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
