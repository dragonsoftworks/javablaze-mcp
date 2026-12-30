package com.dragonsoftworks.javablaze.index.web.ts;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** The small values and wrappers that type expressions share. */
final class TyValues {

    private TyValues() {}

    /** What {@code this} is: the instance, or the class itself in a static member. */
    static @Nullable Ty self(Node e) {
        Node c = Scopes.self(e);
        if (c == null) {
            return null;
        }
        Node member = e;
        while (member.parent != null && !member.parent.is("class_body")) {
            member = member.parent;
        }
        return member.of("static") != null || member.is("class_static_block")
                ? new Ty.Stat(c)
                : new Ty.Inst(c, List.of());
    }

    /** A tuple as the array of what its items are. */
    static @Nullable Ty widened(@Nullable Ty t) {
        if (!(t instanceof Ty.Tuple p)) {
            return t;
        }
        Ty one = null;
        for (Ty x : p.of()) {
            one = union(one, x);
        }
        return new Ty.Ext("Array", listOf(one));
    }

    static List<Ty> listOf(@Nullable Ty t) {
        List<Ty> out = new ArrayList<>(1);
        out.add(t);
        return out;
    }

    static @Nullable Ty union(@Nullable Ty a, @Nullable Ty b) {
        if (a == null || a.equals(b)) {
            return b;
        }
        if (b == null) {
            return a;
        }
        Set<Ty> all = new LinkedHashSet<>();
        for (Ty t : List.of(a, b)) {
            if (t instanceof Ty.Union u) {
                all.addAll(u.of());
            } else {
                all.add(t);
            }
        }
        return all.size() > 12 ? null : new Ty.Union(List.copyOf(all));
    }

    static List<Node> arguments(Node call) {
        Node a = call.get("arguments");
        return a == null ? List.of() : a.parts();
    }

    static void returns(Node n, List<Node> out) {
        List<Node> found = new ArrayList<>();
        given(n, "return_statement", found);
        found.stream().map(Node::first).filter(Objects::nonNull).forEach(out::add);
    }

    /** The statements of a kind that belong to a function itself, not to one inside it. */
    static void given(Node n, String kind, List<Node> out) {
        for (Node c : n.children) {
            if (c.is(kind)) {
                out.add(c);
            } else if (!c.is(Scopes.FUNCTIONS) && !c.is(Scopes.CLASSES)) {
                given(c, kind, out);
            }
        }
    }

    static Ty tuple(@Nullable Ty a, @Nullable Ty b) {
        List<Ty> of = new ArrayList<>();
        of.add(a);
        of.add(b);
        return new Ty.Tuple(of);
    }

    /** The inside of a wrapper of this name, or the type itself when it is not wrapped. */
    static @Nullable Ty unwrap(@Nullable Ty t, String wrapper) {
        return t instanceof Ty.Ext e && e.name().equals(wrapper) ? e.arg(0) : t;
    }

    /** The class a class value makes, for {@code inject(X)} and its like. */
    static @Nullable Ty instance(@Nullable Ty t) {
        if (t instanceof Ty.Stat s) {
            return new Ty.Inst(s.decl(), List.of());
        }
        if (t instanceof Ty.Inst i) {
            return i;
        }
        if (t instanceof Ty.Group g) {
            return g;
        }
        return t instanceof Ty.Ext e
                ? "InjectionToken".equals(e.name())
                        ? e.arg(0)
                        : e.name().startsWith("library:")
                                ? Library.named(e.name().substring(8), List.of())
                                : null
                : null;
    }
}
