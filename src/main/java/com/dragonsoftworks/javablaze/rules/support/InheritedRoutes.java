package com.dragonsoftworks.javablaze.rules.support;

import com.dragonsoftworks.javablaze.model.Corpus;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.rules.Endpoint;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * Routes written in an abstract class, served by the classes that extend it: one row per path of
 * each such class, cited at the method that runs. A route no project class inherits stays as
 * written.
 */
public final class InheritedRoutes {

    private InheritedRoutes() {}

    /** Reads the class-level paths of a type by its simple name; null when it has none. */
    public static void apply(Corpus index, Function<String, List<String>> prefixOf) {
        List<Route> out = new ArrayList<>();
        for (Route r : index.routes()) {
            FType owner = r.functional() || r.handler() == null ? null : abstractOwner(index, r);
            List<Route> served = owner == null ? List.of() : served(index, r, owner, prefixOf);
            out.addAll(served.isEmpty() ? List.of(r) : served);
        }
        index.routes().clear();
        index.routes().addAll(out);
    }

    private static FType abstractOwner(Corpus index, Route r) {
        for (FType t : index.types(Names.simple(r.owner()))) {
            if (t.isAbstract && t.file.path.equals(r.file()) && t.display().equals(r.owner())) {
                return t;
            }
        }
        return null;
    }

    private static List<Route> served(
            Corpus index, Route r, FType owner, Function<String, List<String>> prefixOf) {
        List<String> written = prefixOf(chain(index, owner), prefixOf);
        FMethod handler = owner.methodAt(r.handler(), r.line());
        if (handler == null) {
            return List.of();
        }
        List<Route> out = new ArrayList<>();
        for (FType t : index.allTypes()) {
            List<FType> chain = t.isAbstract || t.isInterface ? List.of() : chain(index, t);
            int at = chain.indexOf(owner);
            if (at < 1 || chain.subList(0, at).stream().anyMatch(c -> declares(c, handler))) {
                continue;
            }
            written.stream()
                    .map(own -> Endpoint.joinPath(own, ""))
                    .filter(base -> isUnder(r.path(), base))
                    .findFirst()
                    .ifPresent(base -> move(r, base, prefixOf(chain, prefixOf), out));
        }
        return out.stream().distinct().toList();
    }

    private static boolean isUnder(String path, String base) {
        return path.equals(base) || path.startsWith("/".equals(base) ? "/" : base + "/");
    }

    /** Adds the route under each of the prefixes, in place of its base. */
    private static void move(Route r, String base, List<String> prefixes, List<Route> out) {
        String rest = r.path().substring("/".equals(base) ? 0 : base.length());
        for (String prefix : prefixes) {
            out.add(
                    new Route(
                            r.verb(),
                            Endpoint.joinPath(prefix, rest),
                            r.file(),
                            r.line(),
                            r.handler(),
                            r.owner()));
        }
    }

    /** The class and its project superclasses, nearest first; it ends at a name two types share. */
    private static List<FType> chain(Corpus index, FType from) {
        List<FType> out = new ArrayList<>();
        Set<FType> seen = new HashSet<>();
        FType t = from;
        while (t != null && seen.add(t)) {
            out.add(t);
            FType up = null;
            for (String s : t.supers) {
                List<FType> named = index.types(s);
                if (named.size() == 1 && !named.get(0).isInterface) {
                    up = named.get(0);
                }
            }
            t = up;
        }
        return out;
    }

    private static List<String> prefixOf(
            List<FType> chain, Function<String, List<String>> prefixOf) {
        for (FType t : chain) {
            List<String> own = prefixOf.apply(t.simple);
            if (own != null) {
                return own;
            }
        }
        return List.of("");
    }

    private static boolean declares(FType t, FMethod handler) {
        for (FMethod m : t.methods) {
            if (m.overrides(handler)) {
                return true;
            }
        }
        return false;
    }
}
