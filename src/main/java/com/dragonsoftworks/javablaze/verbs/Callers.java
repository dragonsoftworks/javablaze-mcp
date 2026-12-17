package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.Route;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** {@code callers}: who calls a method, a route's handler or a config key's accessors. */
record Callers(Lookup lookup) {

    String of(String target, int page) {
        List<FMethod> targets = lookup.findMethods(target);
        if (!targets.isEmpty()) {
            return methodReply(target, targets, page);
        }
        List<Lookup.Hit> inherited = lookup.inheritedHits(target);
        if (!inherited.isEmpty()) {
            return inheritedReply(target, inherited, page);
        }
        String key = lookup.configKey(target, "callers");
        boolean typeOnly = key.startsWith("Not found") && !lookup.findTypes(target).isEmpty();
        // a type has uses, not callers: name the verbs that list them
        return typeOnly
                ? key
                        + " as a method; it is a type: ask `impact "
                        + target
                        + "` or `search "
                        + target
                        + "` for its uses"
                : key;
    }

    private String methodReply(String target, List<FMethod> targets, int page) {
        StringBuilder out = new StringBuilder("Read as: callers " + target + " (method)\n");
        out.append("targets: ")
                .append(String.join(", ", targets.stream().map(Lookup::methodAt).toList()))
                .append('\n');
        targets.stream().map(lookup::configBlock).distinct().forEach(out::append);
        out.append("callers:\n");
        List<Lookup.Hit> hits = lookup.directCallers(targets);
        List<String> routes = routeRows(targets);
        List<Lookup.Hit> tests = lookup.testCallers(targets);
        List<String> rows = new ArrayList<>();
        hits.forEach(h -> rows.add(Lookup.row(h)));
        rows.addAll(routes);
        tests.forEach(h -> rows.add(Lookup.row(h, "test")));
        Reply.paged(out, rows, page);
        long ambiguous = hits.stream().filter(h -> h.res().candidates().size() > 1).count();
        out.append("Found " + (hits.size() + routes.size()) + " (" + ambiguous + " ambiguous).");
        return tests.isEmpty()
                ? out.toString()
                : out.append(" " + tests.size() + " in tests.").toString();
    }

    /** A route whose handler is a target is its caller: the framework calls it. */
    private List<String> routeRows(List<FMethod> targets) {
        return lookup.index.routes().stream()
                .filter(r ->
                        r.handler() != null
                                && targets.stream().anyMatch(m -> Lookup.handles(r, m, 0)))
                .map(r -> "  route " + r.verb() + " " + r.path() + " [" + routeKind(r) + "]")
                .distinct()
                .sorted()
                .toList();
    }

    private static String routeKind(Route r) {
        return r.functional() ? "functional route" : "annotation route";
    }

    private String inheritedReply(String target, List<Lookup.Hit> hits, int page) {
        StringBuilder out =
                new StringBuilder("Read as: callers " + target + " (method)\ncallers:\n");
        Reply.paged(out, hits.stream().map(Lookup::row).toList(), page);
        return out.append("Found " + hits.size() + " (0 ambiguous).").toString();
    }

    /** A route: its handler and file lines, and the handler's callers. */
    String route(String verb, String target, int page) {
        int space = target.indexOf(' ');
        String http = target.substring(0, space);
        String path = target.substring(space + 1).trim();
        List<Route> rows =
                lookup.index.routes().stream()
                        .filter(r -> r.verb().equals(http) && r.path().equals(path))
                        .sorted(Comparator.comparing(Route::file).thenComparingInt(Route::line))
                        .toList();
        if (rows.isEmpty()) {
            return "Not found: " + target;
        }
        StringBuilder out = new StringBuilder("Read as: " + verb + " " + target + " (route)\n");
        List<FMethod> handlers = new ArrayList<>();
        for (Route r : rows) {
            List<FMethod> ms =
                    r.handler() == null
                            ? List.of()
                            : lookup.findMethods(r.owner() + "." + r.handler());
            handlers.addAll(ms);
            out.append("handler: ").append(Lookup.handlerText(r)).append(' ');
            out.append(
                    ms.size() == 1
                            ? Lookup.rel(ms.get(0).owner.file.path) + ":" + ms.get(0).line
                            : Lookup.rel(r.file()) + ":" + r.line());
            out.append('\n');
        }
        List<Lookup.Hit> hits = lookup.directCallers(handlers);
        List<Lookup.Hit> tests = lookup.testCallers(handlers);
        out.append("callers:\n");
        Reply.paged(
                out,
                Stream.concat(
                                hits.stream().map(Lookup::row),
                                tests.stream().map(h -> Lookup.row(h, "test")))
                        .toList(),
                page);
        return out.append(Reply.found(hits.size())).toString();
    }
}
