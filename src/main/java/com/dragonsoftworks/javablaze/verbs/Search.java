package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Route;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** {@code search}: declarations, members, routes and config keys whose name matches a pattern. */
record Search(Lookup lookup) {

    String of(String pattern, int page) {
        boolean glob = pattern.contains("*") || pattern.contains("?");
        Pattern exact = glob(pattern);
        String needle = pattern.toLowerCase(Locale.ROOT);
        List<FType> named = new ArrayList<>();
        List<FType> near = new ArrayList<>();
        for (FFile f : lookup.index.files()) {
            for (FType t : f.types) {
                if (matches(exact, t.simple) || matches(exact, t.display())) {
                    named.add(t);
                } else if (!glob && t.simple.toLowerCase(Locale.ROOT).contains(needle)) {
                    near.add(t);
                }
            }
        }
        near.sort(
                Comparator.comparingInt((FType t) -> t.simple.length()).thenComparing(t -> t.fqn));
        List<FType> found = Stream.concat(named.stream(), near.stream()).toList();
        List<String> types = declarations(found);
        List<String> members = members(named, exact);
        List<String> routes = routes(glob, exact, needle);
        boolean nothing = types.isEmpty() && members.isEmpty() && routes.isEmpty();
        StringBuilder out = new StringBuilder();
        if (nothing && !glob && lookup.config.known(pattern)) {
            Reply.section(out, "config", lookup.configRows(pattern), page);
            return out.toString();
        }
        if (nothing) {
            return "Not found: " + pattern;
        }
        Reply.section(out, "declarations", types, page);
        Reply.section(out, "members", sortedUnique(members), page);
        Reply.section(out, "routes", routes, page);
        return out.toString();
    }

    /** Types by simple name; the full name only where two of them share the simple one. */
    private static List<String> declarations(List<FType> found) {
        Map<String, Set<String>> fqns = new HashMap<>();
        found.forEach(t -> fqns.computeIfAbsent(t.simple, k -> new HashSet<>()).add(t.fqn));
        List<String> rows = new ArrayList<>();
        for (FType t : found) {
            String name = fqns.get(t.simple).size() > 1 ? t.fqn : t.simple;
            rows.add(Lookup.row(t.file.path, t.line, name));
        }
        return new ArrayList<>(new LinkedHashSet<>(rows));
    }

    /** Routes whose path or handler matches: a glob whole, any other text as a part. */
    private List<String> routes(boolean glob, Pattern exact, String needle) {
        List<String> rows = new ArrayList<>();
        for (Route r : lookup.routesMatching("")) {
            String handler = Lookup.handlerText(r);
            String full = r.verb() + " " + r.path();
            boolean hit =
                    glob
                            ? matches(exact, r.path()) || matches(exact, full)
                                    || (handler != null && matches(exact, handler))
                            : full.toLowerCase(Locale.ROOT).contains(needle)
                                    || (handler != null
                                            && handler.toLowerCase(Locale.ROOT).contains(needle));
            if (hit) {
                rows.add(EntryPoints.routeRow(r));
            }
        }
        return rows;
    }

    private static Pattern glob(String pattern) {
        // regex: turns the user's name glob into a name matcher, not code text
        String regex = pattern.replace(".", "\\.").replace("*", ".*").replace("?", ".");
        // regex: compiles the glob built above
        return Pattern.compile(regex, Pattern.CASE_INSENSITIVE);
    }

    private static boolean matches(Pattern glob, String name) {
        // regex: matches the user's name glob against a declared name, not code text
        return glob.matcher(name).matches();
    }

    private List<String> members(List<FType> named, Pattern exact) {
        List<String> members = new ArrayList<>();
        for (FFile f : lookup.index.files()) {
            for (FType t : f.types) {
                for (FMethod m : t.methods) {
                    boolean hit =
                            named.contains(t)
                                    || matches(exact, m.name)
                                    || matches(exact, t.simple + "." + m.name);
                    if (hit) {
                        members.add(Lookup.row(f.path, m.line, m.display()));
                    }
                }
            }
        }
        return members;
    }

    private static List<String> sortedUnique(List<String> rows) {
        return new ArrayList<>(new TreeSet<>(rows));
    }
}
