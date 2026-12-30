package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.web.UiRoute;
import com.dragonsoftworks.javablaze.rules.spring.SpringListeners;
import com.dragonsoftworks.javablaze.rules.spring.SpringRules;
import com.dragonsoftworks.javablaze.rules.support.Names;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.stream.Stream;

/** {@code entry_points}: the routes, listeners and scheduled methods. */
record EntryPoints(Lookup lookup) {

    private static final List<String> GROUPS =
            List.of("routes", "listeners", "scheduled", "ui routes");

    String of(String substring, int page) {
        boolean named = GROUPS.contains(substring);
        String filter = named ? "" : unquote(substring);
        List<Route> routes = lookup.routesMatching(filter);
        StringBuilder out = new StringBuilder();
        SortedMap<String, Reply.Row> listeners = new TreeMap<>();
        SortedMap<String, Reply.Row> scheduled = new TreeMap<>();
        scan(listeners, scheduled, filter);
        if (shows(named, substring, "routes")) {
            group(out, "routes", routes.stream().map(EntryPoints::routeRow).toList(), page);
        }
        if (shows(named, substring, "listeners")) {
            group(out, "listeners", List.copyOf(listeners.values()), page);
        }
        if (shows(named, substring, "scheduled")) {
            group(out, "scheduled", List.copyOf(scheduled.values()), page);
        }
        if (shows(named, substring, "ui routes")) {
            group(out, "ui routes", uiRows(filter), page);
        }
        if (out.isEmpty()) {
            Reply.sectionOrZero(out, "entry_points", List.of(), page);
        }
        return out.toString();
    }

    /** Collects the listener and scheduled rows whose annotation or method matches. */
    private void scan(
            SortedMap<String, Reply.Row> listeners,
            SortedMap<String, Reply.Row> scheduled,
            String filter) {
        for (FFile f : lookup.index.files()) {
            for (FType t : f.types) {
                for (SpringListeners.TypeListener l : lookup.listeners.types(t)) {
                    entry(l, filter).ifPresent(e -> listeners.put(e.key(), e.row()));
                }
                for (FMethod m : t.methods) {
                    listener(t, m, filter)
                            .ifPresent(e ->
                                    (e.scheduled() ? scheduled : listeners).put(e.key(), e.row()));
                    handler(t, m, filter).ifPresent(e -> listeners.put(e.key(), e.row()));
                }
            }
        }
    }

    /** The type listener row when its kind or owner matches the filter. */
    private Optional<Entry> entry(SpringListeners.TypeListener l, String substring) {
        if (!(l.type().display() + l.kind()).contains(substring)) {
            return Optional.empty();
        }
        String subject = l.kind() + " -> " + l.who();
        String file = Lookup.rel(l.type().file.path);
        String key = file + ":" + String.format("%07d", l.line()) + l.keyTail();
        return Optional.of(new Entry(key, Lookup.row(file, l.line(), subject), false));
    }

    /** Whether the named group prints: a group-name filter prints only that group. */
    private static boolean shows(boolean named, String filter, String label) {
        return !named || label.equals(filter);
    }

    private List<Reply.Row> uiRows(String substring) {
        if (lookup.index.webFiles().isEmpty()) {
            return List.of();
        }
        return Stream.concat(
                        lookup.index.web().uiRoutes().stream(),
                        lookup.index.symbols().screens().stream())
                .sorted(Comparator.comparing(UiRoute::file).thenComparingInt(UiRoute::line))
                .map(EntryPoints::uiRow)
                .filter(row -> row.flat().contains(substring))
                .toList();
    }

    private static String unquote(String word) {
        if (word.length() > 1
                && (word.charAt(0) == '"' || word.charAt(0) == '\'')
                && word.charAt(word.length() - 1) == word.charAt(0)) {
            return word.substring(1, word.length() - 1);
        }
        return word;
    }

    private static Reply.Row uiRow(UiRoute u) {
        List<String> tags = new ArrayList<>();
        if (!u.guards().isEmpty()) {
            tags.add("guard " + String.join(", ", u.guards()));
        }
        if (u.notMounted()) {
            tags.add("not mounted");
        }
        return Lookup.row(
                u.file(), u.line(), u.path() + " -> " + u.component(), tags.toArray(String[]::new));
    }

    private static void group(StringBuilder out, String label, List<Reply.Row> rows, int page) {
        Reply.section(out, label, rows, page);
    }

    /** The route as a row: its cite, the verb and path, the handler. */
    static Reply.Row routeRow(Route r) {
        String handler = Lookup.handlerText(r);
        return Lookup.row(
                r.file(),
                r.line(),
                r.verb()
                        + (r.path().isEmpty() ? "" : " " + r.path())
                        + (handler == null ? "" : " -> " + handler));
    }

    private record Entry(String key, Reply.Row row, boolean scheduled) {}

    private Optional<Entry> listener(FType t, FMethod m, String substring) {
        return kinds(t, m).stream()
                .filter(a -> (m.display() + a).contains(substring))
                .findFirst()
                .map(a -> {
                    String name = simple(a);
                    String timing = SpringRules.SCHEDULED.contains(name) ? m.schedule : null;
                    return entry(t, m, name, m.annotationLine(name), timing);
                });
    }

    /** The row of a handler method of a class-level broker listener. */
    private Optional<Entry> handler(FType t, FMethod m, String substring) {
        return SpringRules.HANDLERS.entrySet().stream()
                .filter(h -> m.annotations.contains(h.getKey()))
                .filter(h -> t.annotations.contains(h.getValue()))
                .filter(h -> (m.display() + h.getValue()).contains(substring))
                .findFirst()
                .map(h -> entry(t, m, h.getValue(), m.annotationLine(h.getKey()), t.channel));
    }

    private static Entry entry(FType t, FMethod m, String name, int line, String detail) {
        String file = Lookup.rel(t.file.path);
        String key = file + ":" + String.format("%07d", line) + m.name;
        String subject = name + " -> " + m.display() + (detail != null ? "  " + detail : "");
        boolean scheduled = SpringRules.SCHEDULED.contains(name);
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
        return kinds;
    }
}
