package com.dragonsoftworks.javablaze.packs.spring;

import com.dragonsoftworks.javablaze.model.Corpus;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Route;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Puts the mount prefix on functional routes: a type that implements a catalog interface mounts its
 * routes under the literal its registration method returns (own or inherited, by name).
 */
public final class SpringMounts {

    /**
     * A type that implements {@code iface} mounts its routes under {@code prefix} plus the literal
     * that {@code method} returns through {@code factory}.
     */
    private record Mount(String iface, String method, String factory, String prefix) {}

    /** Halo mounts custom endpoints under /apis/. */
    private static final List<Mount> MOUNTS =
            List.of(
                    new Mount(
                            "run.halo.app.core.extension.endpoint.CustomEndpoint",
                            "groupVersion",
                            "parseAPIVersion",
                            "/apis/"));

    private SpringMounts() {}

    public static void apply(Corpus index) {
        List<Route> out = new ArrayList<>();
        for (Route r : index.routes()) {
            out.add(r.functional() ? mount(index, r) : r);
        }
        index.routes().clear();
        index.routes().addAll(out);
    }

    private static Route mount(Corpus index, Route r) {
        String simple = r.owner().substring(r.owner().lastIndexOf('.') + 1);
        for (Mount row : MOUNTS) {
            String iface = row.iface();
            String face = iface.substring(iface.lastIndexOf('.') + 1);
            for (FType t : index.types(simple)) {
                if (!reaches(index, t, face, new HashSet<>())) {
                    continue;
                }
                String lit = literal(index, t, row, new HashSet<>());
                if (lit == null) {
                    return with(r, r.path(), "mount prefix unknown");
                }
                return with(r, row.prefix() + lit + r.path(), r.note());
            }
        }
        return r;
    }

    private static Route with(Route r, String path, String note) {
        return new Route(
                r.verb(),
                path,
                r.file(),
                r.line(),
                r.handler(),
                r.owner(),
                r.recv(),
                r.endLine(),
                r.enclosing(),
                note);
    }

    private static boolean reaches(Corpus index, FType t, String face, Set<FType> seen) {
        if (!seen.add(t)) {
            return false;
        }
        for (String s : t.supers) {
            if (s.equals(face)) {
                return true;
            }
            for (FType up : index.types(s)) {
                if (reaches(index, up, face, seen)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The literal of the nearest registration method on the type or above it, or null. */
    private static String literal(Corpus index, FType t, Mount row, Set<FType> seen) {
        if (!seen.add(t)) {
            return null;
        }
        for (FMethod m : t.methods) {
            boolean own = row.method().equals(m.name) && m.mount != null;
            if (own && row.factory().equals(m.mount[0])) {
                return m.mount[1];
            }
        }
        for (String s : t.supers) {
            for (FType up : index.types(s)) {
                String lit = literal(index, up, row, seen);
                if (lit != null) {
                    return lit;
                }
            }
        }
        return null;
    }
}
