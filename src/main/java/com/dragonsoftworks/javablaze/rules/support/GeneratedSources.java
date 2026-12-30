package com.dragonsoftworks.javablaze.rules.support;

import com.dragonsoftworks.javablaze.model.Corpus;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Route;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Routes a project type inherits from a generated interface, cited at its override. The generated
 * file itself gets no row: it is read for resolution only.
 */
public final class GeneratedSources {

    private GeneratedSources() {}

    public static void apply(
            Corpus index, List<FFile> generated, Function<FFile, List<Route>> routesOf) {
        Map<String, List<Route>> routesByType = new HashMap<>();
        Map<String, List<String>> supersByType = new HashMap<>();
        Map<String, FType> typesByOwner = new HashMap<>();
        for (FFile f : generated) {
            for (FType t : f.types) {
                supersByType.put(t.simple, t.supers);
                typesByOwner.put(t.display(), t);
            }
            for (Route r : routesOf.apply(f)) {
                routesByType.computeIfAbsent(r.owner(), k -> new ArrayList<>()).add(r);
            }
        }
        if (routesByType.isEmpty()) {
            return;
        }
        inheritInto(index, routesByType, supersByType, typesByOwner);
        sortRoutes(index);
    }

    private static void inheritInto(
            Corpus index,
            Map<String, List<Route>> routesByType,
            Map<String, List<String>> supersByType,
            Map<String, FType> typesByOwner) {
        List<FType> projectTypes = new ArrayList<>(index.allTypes());
        projectTypes.sort(
                Comparator.comparing((FType t) -> t.file.path).thenComparing(t -> t.line));
        for (FType t : projectTypes) {
            Set<String> seen = new HashSet<>();
            for (String s : t.supers) {
                collect(s, supersByType, seen);
            }
            for (String g : seen) {
                FType generatedType = typesByOwner.get(g);
                for (Route r : routesByType.getOrDefault(g, List.of())) {
                    overrides(index, t, r, generatedType);
                }
            }
        }
    }

    private static void overrides(Corpus index, FType t, Route r, FType generated) {
        FMethod base = generated == null ? null : generated.methodAt(r.handler(), r.line());
        if (base == null) {
            return;
        }
        for (FMethod m : t.methods) {
            if (m.overrides(base)) {
                add(index, t, m, r);
            }
        }
    }

    private static void sortRoutes(Corpus index) {
        index.routes()
                .sort(
                        Comparator.comparing(Route::file)
                                .thenComparingInt(Route::line)
                                .thenComparing(Route::verb)
                                .thenComparing(Route::path));
    }

    private static void collect(String s, Map<String, List<String>> supers, Set<String> seen) {
        if (supers.containsKey(s) && seen.add(s)) {
            for (String up : supers.get(s)) {
                collect(up, supers, seen);
            }
        }
    }

    private static void add(Corpus index, FType t, FMethod m, Route r) {
        index.routes().add(new Route(r.verb(), r.path(), t.file.path, m.line, m.name, t.display()));
    }
}
