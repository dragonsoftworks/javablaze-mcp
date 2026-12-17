package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.model.FFile;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** {@code overview}: counts, the largest packages, background entries. */
record Overview(Lookup lookup, EntryPoints entries) {

    private static final int ROWS = 15;

    String of() {
        int types = 0;
        int methods = 0;
        Map<String, Integer> byPackage = new TreeMap<>();
        for (FFile f : lookup.index.files()) {
            types += f.types.size();
            byPackage.merge(f.pkg, f.types.size(), Integer::sum);
            methods += f.types.stream().mapToInt(t -> t.methods.size()).sum();
        }
        int routes = lookup.index.routes().size();
        StringBuilder out =
                new StringBuilder(
                        "overview — "
                                + lookup.index.files().size()
                                + " files, "
                                + types
                                + " types, "
                                + methods
                                + " methods, "
                                + lookup.index.packages().size()
                                + " packages"
                                + (routes == 0 ? "" : ", " + routes + " routes")
                                + "\n");
        packages(out, byPackage);
        background(out);
        return out.toString();
    }

    private static void packages(StringBuilder out, Map<String, Integer> byPackage) {
        List<Map.Entry<String, Integer>> top =
                byPackage.entrySet().stream()
                        .sorted(
                                Map.Entry.<String, Integer>comparingByValue()
                                        .reversed()
                                        .thenComparing(Map.Entry.comparingByKey()))
                        .limit(ROWS)
                        .toList();
        out.append("largest packages — ").append(top.size()).append('\n');
        top.forEach(e ->
                out.append("  ").append(e.getKey()).append("  ").append(e.getValue()).append('\n'));
    }

    private void background(StringBuilder out) {
        List<String> rows = entries.backgroundRows();
        if (rows.isEmpty()) {
            return;
        }
        out.append("background entries — ").append(rows.size()).append('\n');
        rows.stream().limit(ROWS).forEach(r -> out.append(r).append('\n'));
        if (rows.size() > ROWS) {
            out.append("  (+" + (rows.size() - ROWS) + " more; entry_points lists all)\n");
        }
    }
}
