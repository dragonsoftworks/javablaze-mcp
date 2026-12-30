package com.dragonsoftworks.javablaze.rules.support;

import com.dragonsoftworks.javablaze.model.Corpus;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.rules.Endpoint;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * Routes written in an abstract class or an interface, served by the classes that extend or
 * implement it: one row per path of each such class, cited at the method that runs. A route no
 * project class inherits stays as written.
 */
public final class InheritedRoutes {

    private InheritedRoutes() {}

    /** Reads the class-level paths of a type by its simple name; null when it has none. */
    public static void apply(Corpus index, Function<String, List<String>> prefixOf) {
        List<Route> out = new ArrayList<>();
        for (Route r : index.routes()) {
            FType owner = r.functional() || r.handler() == null ? null : abstractOwner(index, r);
            if (owner == null) {
                out.add(r);
            } else if (owner.isInterface) {
                out.addAll(servedInterface(index, r, owner, prefixOf));
            } else {
                out.addAll(served(index, r, owner, prefixOf));
            }
        }
        index.routes().clear();
        index.routes().addAll(out);
    }

    private static FType abstractOwner(Corpus index, Route r) {
        for (FType t : index.types(Names.simple(r.owner()))) {
            if ((t.isAbstract || t.isInterface)
                    && t.file.path.equals(r.file())
                    && t.display().equals(r.owner())) {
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
        String base = baseOf(r.path(), written);
        if (base == null) {
            return List.of(r);
        }
        boolean inherited = false;
        List<Route> out = new ArrayList<>();
        for (FType t : index.allTypes()) {
            List<FType> chain = t.isAbstract || t.isInterface ? List.of() : chain(index, t);
            int at = chain.indexOf(owner);
            if (at < 1) {
                continue;
            }
            inherited = true;
            List<FMethod> overrides = overrides(chain.subList(0, at), handler);
            addServed(index, r, overrides, base, prefixOf(chain, prefixOf), t, out);
        }
        return inherited ? out.stream().distinct().toList() : List.of(r);
    }

    private static void addServed(
            Corpus index,
            Route r,
            List<FMethod> overrides,
            String base,
            List<String> prefixes,
            FType controller,
            List<Route> out) {
        if (!overrides.isEmpty() && hasRoute(index, overrides.get(0))) {
            return;
        }
        if (overrides.isEmpty()) {
            move(r, base, prefixes, null, controller, out);
        } else {
            move(r, base, prefixes, overrides.get(0), controller, out);
        }
    }

    private static List<Route> servedInterface(
            Corpus index, Route r, FType owner, Function<String, List<String>> prefixOf) {
        List<String> written = prefixOf(chain(index, owner), prefixOf);
        String base = baseOf(r.path(), written);
        if (base == null) {
            return List.of(r);
        }
        FMethod handler = owner.methodAt(r.handler(), r.line());
        boolean implemented = false;
        List<Route> out = new ArrayList<>();
        for (FType t : index.allTypes()) {
            if (t.isAbstract || t.isInterface) {
                continue;
            }
            List<FType> chain = chain(index, t);
            int at = chain.indexOf(owner);
            if (at < 1) {
                continue;
            }
            implemented = true;
            List<FMethod> overrides = overrides(chain.subList(0, at), handler);
            if (overrides.stream().anyMatch(m -> hasRoute(index, m))) {
                continue;
            }
            FMethod impl = overrides.isEmpty() ? null : overrides.get(0);
            move(r, base, prefixOf(chain, prefixOf), impl, t, out);
        }
        return implemented ? out.stream().distinct().toList() : List.of(r);
    }

    private static List<FMethod> overrides(List<FType> chain, FMethod handler) {
        List<FMethod> out = new ArrayList<>();
        if (handler == null) {
            return out;
        }
        for (FType c : chain) {
            if (c.isInterface) {
                continue;
            }
            for (FMethod m : c.methods) {
                if (m.overrides(handler)) {
                    out.add(m);
                }
            }
        }
        return out;
    }

    private static boolean hasRoute(Corpus index, FMethod m) {
        String owner = m.owner.display();
        for (Route r : index.routes()) {
            if (r.owner().equals(owner)
                    && r.file().equals(m.owner.file.path)
                    && r.handler().equals(m.name)
                    && r.at(m)) {
                return true;
            }
        }
        return false;
    }

    private static String baseOf(String path, List<String> prefixes) {
        for (String prefix : prefixes) {
            String base = Endpoint.joinPath(prefix, "");
            if (isUnder(path, base)) {
                return base;
            }
        }
        return null;
    }

    private static boolean isUnder(String path, String base) {
        return path.equals(base) || path.startsWith("/".equals(base) ? "/" : base + "/");
    }

    private static void move(
            Route r,
            String base,
            List<String> prefixes,
            FMethod impl,
            FType controller,
            List<Route> out) {
        String rest = r.path().substring("/".equals(base) ? 0 : base.length());
        String concrete = controller.fqn;
        for (String prefix : prefixes) {
            String path = Endpoint.joinPath(prefix, rest);
            if (impl == null) {
                out.add(
                        new Route(
                                r.verb(),
                                path,
                                r.file(),
                                r.line(),
                                r.handler(),
                                r.owner(),
                                null,
                                0,
                                null,
                                concrete));
            } else {
                out.add(
                        new Route(
                                r.verb(),
                                path,
                                impl.owner.file.path,
                                impl.line,
                                impl.name,
                                impl.owner.display(),
                                null,
                                0,
                                null,
                                concrete));
            }
        }
    }

    /** The class, its project superclasses, then its project interfaces, nearest first. */
    private static List<FType> chain(Corpus index, FType from) {
        List<FType> out = classChain(index, from);
        Set<FType> seen = new HashSet<>(out);
        Deque<FType> pending = new ArrayDeque<>(out);
        while (!pending.isEmpty()) {
            FType t = pending.removeFirst();
            for (String s : t.supers) {
                FType up = soleInterface(index, s);
                if (up != null && seen.add(up)) {
                    out.add(up);
                    pending.addLast(up);
                }
            }
        }
        return out;
    }

    private static List<FType> classChain(Corpus index, FType from) {
        List<FType> out = new ArrayList<>();
        Set<FType> seen = new HashSet<>();
        FType t = from;
        while (t != null && seen.add(t)) {
            out.add(t);
            t = superclass(index, t);
        }
        return out;
    }

    private static FType superclass(Corpus index, FType t) {
        FType up = null;
        for (String s : t.supers) {
            List<FType> named = index.types(s);
            if (named.size() == 1 && !named.get(0).isInterface) {
                up = named.get(0);
            }
        }
        return up;
    }

    private static FType soleInterface(Corpus index, String s) {
        List<FType> named = index.types(s);
        if (named.size() != 1 || !named.get(0).isInterface) {
            return null;
        }
        return named.get(0);
    }

    private static List<String> prefixOf(
            List<FType> chain, Function<String, List<String>> prefixOf) {
        for (FType t : chain) {
            List<String> own = prefixOf.apply(t.fqn);
            if (own != null) {
                return own;
            }
        }
        return List.of("");
    }
}
