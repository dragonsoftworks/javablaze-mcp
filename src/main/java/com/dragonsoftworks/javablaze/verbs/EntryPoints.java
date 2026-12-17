package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.rules.spring.SpringRules;
import com.dragonsoftworks.javablaze.rules.support.Names;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;

/** {@code entry_points}: the routes, listeners and scheduled methods. */
record EntryPoints(Lookup lookup) {

    String of(String substring, int page) {
        List<Route> routes = lookup.routesMatching(substring);
        StringBuilder out = new StringBuilder();
        SortedMap<String, String> listeners = new TreeMap<>();
        SortedMap<String, String> scheduled = new TreeMap<>();
        for (FFile f : lookup.index.files()) {
            for (FType t : f.types) {
                for (FMethod m : t.methods) {
                    listener(t, m, substring)
                            .ifPresent(
                                    e ->
                                            (e.scheduled() ? scheduled : listeners)
                                                    .put(e.key(), e.row()));
                }
            }
        }
        group(out, "routes", routes.stream().map(EntryPoints::routeRow).toList(), page);
        group(out, "listeners", List.copyOf(listeners.values()), page);
        group(out, "scheduled", List.copyOf(scheduled.values()), page);
        group(out, "ui routes", uiRows(substring), page);
        return out.toString();
    }

    private List<String> uiRows(String substring) {
        return lookup.index.web().uiRoutes().stream()
                .map(
                        u ->
                                Lookup.row(
                                        u.file(),
                                        u.line(),
                                        u.path() + " -> " + u.component()))
                .filter(row -> row.contains(substring))
                .toList();
    }

    private static void group(StringBuilder out, String label, List<String> rows, int page) {
        Reply.section(out, label, rows, page);
    }

    /** The route as a row: its cite, the verb and path, the handler. */
    static String routeRow(Route r) {
        String handler = Lookup.handlerText(r);
        return Lookup.row(
                r.file(),
                r.line(),
                r.verb()
                        + (r.path().isEmpty() ? "" : " " + r.path())
                        + (handler == null ? "" : " -> " + handler));
    }

    private record Entry(String key, String row, boolean scheduled) {}

    private Optional<Entry> listener(FType t, FMethod m, String substring) {
        try {
            return kinds(t, m).stream()
                    .filter(a -> (m.display() + a).contains(substring))
                    .findFirst()
                    .map(a -> entry(t, m, simple(a), m.annotationLine(simple(a))));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    private static Entry entry(FType t, FMethod m, String name, int line) {
        String file = Lookup.rel(t.file.path);
        String key = file + ":" + String.format("%07d", line) + m.name;
        boolean scheduled = SpringRules.SCHEDULED.equals(name);
        String subject =
                name
                        + " -> "
                        + m.display()
                        + (scheduled && m.schedule != null ? "  " + m.schedule : "");
        return new Entry(key, Lookup.row(file, line, subject), scheduled);
    }

    private static String simple(String annotation) {
        return Names.simple(annotation.startsWith("@") ? annotation.substring(1) : annotation);
    }

    /** The annotations (or the interface) that make the method run on its own, by name. */
    private static List<String> kinds(FType t, FMethod m) {
        List<String> kinds = new ArrayList<>();
        for (String a : m.annotations) {
            String name = simple(a);
            if (SpringRules.LISTENERS.contains(name)
                    || SpringRules.backgroundAnnotation(t.file, name)) {
                kinds.add(a);
            }
        }
        boolean eventListener =
                "onApplicationEvent".equals(m.name) && t.supers.contains("ApplicationListener");
        if (kinds.isEmpty() && eventListener) {
            kinds.add("ApplicationListener");
        }
        return kinds;
    }
}
