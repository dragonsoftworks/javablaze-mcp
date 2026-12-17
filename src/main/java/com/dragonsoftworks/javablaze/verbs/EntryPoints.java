package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.SourceIndex;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.packs.spring.SpringRules;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;

/** {@code entry_points}: the routes and the methods that run on their own. */
record EntryPoints(Lookup lookup) {

    String of(String substring) {
        Guard guard = new Guard();
        List<Route> routes = lookup.routesMatching(substring);
        StringBuilder out =
                new StringBuilder(
                        "Read as: entry_points"
                                + (substring.isEmpty() ? "" : " " + substring)
                                + "\n");
        routes.forEach(r -> out.append(routeRow(r)).append('\n'));
        SortedMap<String, String> listeners = new TreeMap<>();
        for (FFile f : lookup.index.files()) {
            for (FType t : f.types) {
                for (FMethod m : t.methods) {
                    listener(t, m, substring, guard)
                            .ifPresent(e -> listeners.put(e.key(), e.row()));
                }
            }
        }
        listeners.values().forEach(r -> out.append(r).append('\n'));
        return out.append(
                        guard.close(
                                "Found "
                                        + routes.size()
                                        + " routes, "
                                        + listeners.size()
                                        + " listeners."))
                .toString();
    }

    /** The route as an entry row; entry_points and search-free listings share it. */
    static String routeRow(Route r) {
        return "  "
                + r.verb()
                + " "
                + r.path()
                + " -> "
                + Lookup.handlerText(r)
                + "  "
                + Lookup.rel(r.file())
                + ":"
                + r.line();
    }

    private record Entry(String key, String row) {}

    private Optional<Entry> listener(FType t, FMethod m, String substring, Guard guard) {
        try {
            return kinds(t, m).stream()
                    .filter(a -> (m.display() + a).contains(substring))
                    .findFirst()
                    .map(a -> entry(t, m, simple(a)));
        } catch (RuntimeException e) {
            guard.fail();
            return Optional.empty();
        }
    }

    private static Entry entry(FType t, FMethod m, String name) {
        String file = Lookup.rel(t.file.path);
        String key = file + ":" + String.format("%07d", m.line) + m.name;
        boolean background = SpringRules.BACKGROUND.contains(name);
        String row =
                "  "
                        + name
                        + " -> "
                        + m.display()
                        + "  "
                        + file
                        + ":"
                        + m.line
                        + (background ? "  [by name; runs on its own]" : "");
        return new Entry(key, row);
    }

    private static String simple(String annotation) {
        return SourceIndex.last(annotation.startsWith("@") ? annotation.substring(1) : annotation);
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

    /** Entries that run on their own without an event, as overview rows. */
    List<String> backgroundRows() {
        SortedMap<String, String> rows = new TreeMap<>();
        for (FFile f : lookup.index.files()) {
            for (FType t : f.types) {
                for (FMethod m : t.methods) {
                    kinds(t, m).stream()
                            .map(EntryPoints::simple)
                            .filter(name -> !SpringRules.LISTENERS.contains(name))
                            .findFirst()
                            .map(name -> entry(t, m, name))
                            .ifPresent(e -> rows.put(e.key(), e.row()));
                }
            }
        }
        return new ArrayList<>(rows.values());
    }
}
