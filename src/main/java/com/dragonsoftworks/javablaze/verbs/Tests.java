package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.web.WebSymbol;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The section that ends a reply with the tests reaching what it names: one row per test class or
 * spec file, the fewest steps first, then by path.
 */
record Tests(Lookup lookup) {

    /** Methods one row names. */
    private static final int METHODS = 3;

    /**
     * What tests are looked for.
     *
     * @param methods the Java methods named
     * @param types the Java types named
     * @param members the Java fields and constants named
     * @param named the types a first call must be made on, for a method they only inherit
     * @param users main methods that already use the target
     * @param onward whether the methods that read the members are walked up from
     * @param web the TypeScript declarations named
     */
    record Target(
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

    /** Appends the section, at most that many classes. */
    void section(StringBuilder out, Target target, int classes) {
        List<String> rows = rows(List.of(target));
        out.append("tests (").append(rows.size()).append(")\n");
        limited(out, rows, classes);
    }

    /** One row per test class that reaches any of the targets, nearest first. */
    List<String> rows(List<Target> targets) {
        List<Found> found = new ArrayList<>();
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
        return rows.values().stream().map(Tests::row).toList();
    }

    /** The first rows, then how many are left. */
    static void limited(StringBuilder out, List<String> rows, int classes) {
        rows.stream().limit(classes).forEach(out::append);
        if (rows.size() > classes) {
            out.append("  +").append(rows.size() - classes).append(" more\n");
        }
    }

    private static String row(List<Found> ways) {
        Found first = ways.get(0);
        StringBuilder row = new StringBuilder("  ");
        row.append(Lookup.rel(first.file())).append(':').append(first.line());
        if (first.method() != null) {
            List<String> methods = ways.stream().map(Found::method).distinct().toList();
            row.append("  ").append(first.name()).append("  ");
            row.append(String.join(", ", methods.subList(0, Math.min(METHODS, methods.size()))));
            if (methods.size() > METHODS) {
                row.append(", +").append(methods.size() - METHODS);
            }
        }
        if (first.via() != null) {
            row.append("  [through ").append(first.via()).append(']');
        }
        return row.append('\n').toString();
    }
}
