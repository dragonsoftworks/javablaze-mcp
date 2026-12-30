package com.dragonsoftworks.javablaze.rules.support;

import com.dragonsoftworks.javablaze.model.Corpus;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Route;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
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

    /** The generated types by simple name, and the routes each declares. */
    private record Generated(Map<String, List<FType>> types, Map<FType, List<Route>> routes) {

        /**
         * The types a supertype name of a file can mean: a spec may generate a server and clients
         * of one name, which the import, else the package, tells apart.
         */
        List<FType> named(String name, FFile from) {
            List<FType> all = types.getOrDefault(name, List.of());
            String imported = from.single.get(name);
            if (imported != null) {
                return all.stream().filter(t -> imported.equals(fullName(t))).toList();
            }
            List<FType> near =
                    all.stream()
                            .filter(t ->
                                    t.file.pkg.equals(from.pkg) || from.demand.contains(t.file.pkg))
                            .toList();
            return near.isEmpty() ? all : near;
        }

        private static String fullName(FType t) {
            return t.file.pkg.isEmpty() ? t.display() : t.file.pkg + "." + t.display();
        }

        /** Adds the generated types above {@code t}, itself not. */
        void above(FType t, Set<FType> seen) {
            for (String s : t.supers) {
                for (FType up : named(s, t.file)) {
                    if (seen.add(up)) {
                        above(up, seen);
                    }
                }
            }
        }
    }

    public static void apply(
            Corpus index, List<FFile> files, Function<FFile, List<Route>> routesOf) {
        Generated generated = new Generated(new HashMap<>(), new HashMap<>());
        for (FFile f : files) {
            Map<String, FType> byOwner = new HashMap<>();
            for (FType t : f.types) {
                generated.types.computeIfAbsent(t.simple, k -> new ArrayList<>()).add(t);
                byOwner.put(t.display(), t);
            }
            for (Route r : routesOf.apply(f)) {
                FType owner = byOwner.get(r.owner());
                if (owner != null) {
                    generated.routes.computeIfAbsent(owner, k -> new ArrayList<>()).add(r);
                }
            }
        }
        if (generated.routes.isEmpty()) {
            return;
        }
        for (FType t : index.allTypes()) {
            Set<FType> above = new LinkedHashSet<>();
            generated.above(t, above);
            for (FType g : above) {
                for (Route r : generated.routes.getOrDefault(g, List.of())) {
                    inherit(index, t, r, g);
                }
            }
        }
        sortRoutes(index);
    }

    private static void inherit(Corpus index, FType t, Route r, FType generated) {
        FMethod base = generated.methodAt(r.handler(), r.line());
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

    private static void add(Corpus index, FType t, FMethod m, Route r) {
        index.routes().add(new Route(r.verb(), r.path(), t.file.path, m.line, m.name, t.display()));
    }
}
