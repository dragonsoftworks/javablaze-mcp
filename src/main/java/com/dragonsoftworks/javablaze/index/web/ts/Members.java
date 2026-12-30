package com.dragonsoftworks.javablaze.index.web.ts;

import com.dragonsoftworks.javablaze.index.web.ts.Types.Base;
import com.dragonsoftworks.javablaze.index.web.ts.Types.Member;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** The members, supertypes and elements a type has. */
final class Members {

    private final Types types;
    private final Project project;

    Members(Types types, Project project) {
        this.types = Objects.requireNonNull(types);
        this.project = Objects.requireNonNull(project);
    }

    /** What a class extends (and implements), or an interface extends. */
    List<Base> bases(Node c, Map<String, Ty> env, boolean implemented) {
        List<Base> out = new ArrayList<>();
        Node h = c.of("class_heritage");
        if (h != null) {
            extended(h.of("extends_clause"), env, out);
            if (implemented && h.of("implements_clause") != null) {
                h.of("implements_clause").parts().forEach(p -> addBase(types.type(p, env), out));
            }
        }
        Node e = c.of("extends_type_clause");
        if (e != null) {
            e.parts().forEach(p -> addBase(types.type(p, env), out));
        }
        return out;
    }

    /** The class an {@code extends} clause names, with its type arguments. */
    private void extended(@Nullable Node ext, Map<String, Ty> env, List<Base> out) {
        if (ext == null || !(types.of(ext.get("value")) instanceof Ty.Stat s)) {
            return;
        }
        List<Ty> args = new ArrayList<>();
        Node written = ext.get("type_arguments");
        if (written != null) {
            written.parts().forEach(p -> args.add(types.type(p, env)));
        }
        out.add(new Base(s.decl(), args));
    }

    private static void addBase(@Nullable Ty t, List<Base> out) {
        if (t instanceof Ty.Inst i) {
            out.add(new Base(i.decl(), i.args()));
        }
    }

    /** The members a name reaches on a type; several for a union. */
    List<Member> members(@Nullable Ty t, String name) {
        List<Member> out = new ArrayList<>();
        members(t, name, out, 0);
        return out;
    }

    private void members(@Nullable Ty t, String name, List<Member> out, int depth) {
        if (t == null || depth > Types.DEPTH) {
            return;
        }
        switch (t) {
            case Ty.Union u -> u.of().forEach(x -> members(x, name, out, depth + 1));
            case Ty.Inst i ->
                    inherited(
                            i.decl(),
                            WrittenTypes.environment(i.decl(), i.args()),
                            name,
                            out,
                            depth);
            case Ty.Stat s -> inherited(s.decl(), Types.NO_ENV, name, out, depth);
            case Ty.Obj o -> objectMembers(o, name, out, depth);
            case Ty.Group g -> groupMembers(g, name, out);
            default -> {}
        }
    }

    private static void groupMembers(Ty.Group g, String name, List<Member> out) {
        List<Node> own = new ArrayList<>();
        for (Node m : g.decls()) {
            Node n = Scopes.memberName(m);
            if (n != null && name.equals(Scopes.nameText(n))) {
                own.add(m);
            }
        }
        if (!own.isEmpty()) {
            out.add(new Member(g.owner(), own, Types.NO_ENV));
        }
    }

    /** The members of an object by one name; else those its spreads bring in. */
    private void objectMembers(Ty.Obj o, String name, List<Member> out, int depth) {
        List<Node> own = Scopes.members(o.node(), name);
        if (!own.isEmpty()) {
            out.add(new Member(o.node(), own, o.env()));
            return;
        }
        if (!o.node().is("object")) {
            // a type mapped over the keys of another has the members of that one
            members(types.mappedOver(o.node(), o.env()), name, out, depth + 1);
            return;
        }
        for (Node c : o.node().children) {
            if (c.is("spread_element")) {
                members(types.of(c.first()), name, out, depth + 1);
            }
        }
    }

    private void inherited(Node c, Map<String, Ty> env, String name, List<Member> out, int depth) {
        List<Node> own = Scopes.members(c, name);
        if (!own.isEmpty()) {
            out.add(new Member(c, own, env));
            return;
        }
        for (Base b : bases(c, env, false)) {
            int before = out.size();
            if (depth < Types.DEPTH) {
                members(new Ty.Inst(b.decl(), b.args()), name, out, depth + 1);
            }
            if (out.size() > before) {
                return;
            }
        }
    }

    @Nullable Ty member(@Nullable Ty t, String name) {
        if (t == null) {
            return null;
        }
        if (t instanceof Ty.Union u) {
            Ty out = null;
            for (Ty x : u.of()) {
                out = TyValues.union(out, member(x, name));
            }
            return out;
        }
        if (t instanceof Ty.Module m) {
            return types.value(project.export(m.file(), name));
        }
        if (t instanceof Ty.Ext e) {
            Ty known = Library.member(e, name);
            return known != null ? known : describedMember(e, name);
        }
        if (t instanceof Ty.Callback) {
            // an observer object takes in its next what a plain callback takes
            return "next".equals(name) ? t : null;
        }
        if (t instanceof Ty.Stat c && "prototype".equals(name) && c.decl().is(Scopes.CLASSES)) {
            return new Ty.Inst(c.decl(), List.of());
        }
        if (t instanceof Ty.Tuple) {
            return member(TyValues.widened(t), name);
        }
        if (t instanceof Ty.Obj o && types.mappedOver(o.node(), o.env()) != null) {
            return types.mappedAt(o.node(), o.env(), name);
        }
        return declaredMember(t, name);
    }

    private @Nullable Ty describedMember(Ty.Ext e, String name) {
        Ty.Inst i = described(e);
        List<Member> found = i == null ? List.of() : members(i, name);
        return found.isEmpty() ? null : memberType(found.get(0));
    }

    /** The interface that holds the members of a type known by name, or null. */
    Ty.@Nullable Inst described(Ty.Ext e) {
        List<Node> decls = project.known(Declarations.members(e.name()));
        return decls.isEmpty() ? null : new Ty.Inst(decls.get(0), e.args());
    }

    /** What the members of a type say of a name, else its index signature. */
    private @Nullable Ty declaredMember(Ty t, String name) {
        Ty out = null;
        List<Member> found = members(t, name);
        for (Member m : found) {
            Ty one = memberType(t instanceof Ty.Inst ? readOff(t, m) : m);
            boolean state =
                    t instanceof Ty.Group g && g.state().contains(m.decls().get(0)) && one != null;
            out = TyValues.union(out, state ? Library.signal(one) : one);
        }
        return found.isEmpty() ? element(t, null) : out;
    }

    /** A member whose {@code this} stands for the value it is read off. */
    private static Member readOff(Ty value, Member m) {
        Map<String, Ty> env = new HashMap<>(m.env());
        env.put(Types.THIS, value);
        return new Member(m.owner(), m.decls(), env);
    }

    /** Stands before the name of a parameter of the target in a type being matched. */
    private static final String PARAM = "@type:";

    /** The declarations a value name reaches: a local one, else each top-level one. */
    List<Node> valueDeclarations(Node identifier) {
        if (!identifier.is("identifier")) {
            return List.of();
        }
        Node local = Scopes.local(identifier, identifier.text);
        if (local != null) {
            return List.of(local);
        }
        return project.decls(project.top(identifier.source, identifier.text));
    }

    /** What a name proved by {@code instanceof} is, from its known type and the class tested. */
    @Nullable Ty narrowed(@Nullable Ty known, Node tested) {
        Ty target = types.of(tested);
        Node decl = target instanceof Ty.Stat s ? s.decl() : null;
        if (decl == null) {
            return known != null ? known : TyValues.instance(target);
        }
        if (known == null) {
            return new Ty.Inst(decl, List.of());
        }
        if (known instanceof Ty.Union u) {
            Ty out = null;
            for (Ty one : u.of()) {
                Ty.Inst sub = one instanceof Ty.Inst i ? narrow(i, decl) : null;
                if (sub != null) {
                    out = TyValues.union(out, sub);
                }
            }
            return out != null ? out : new Ty.Inst(decl, List.of());
        }
        if (known instanceof Ty.Inst i) {
            Ty.Inst sub = narrow(i, decl);
            return sub != null ? sub : known;
        }
        return known;
    }

    /**
     * A value known as {@code known} once an {@code instanceof} proves it to be a {@code target},
     * with the target's type parameters read from the base; null when it is no subtype.
     */
    Ty.@Nullable Inst narrow(Ty.Inst known, Node target) {
        return narrow(known, target, 0);
    }

    private Ty.@Nullable Inst narrow(Ty.Inst known, Node target, int depth) {
        if (depth > Types.DEPTH) {
            return null;
        }
        if (known.decl() == target) {
            return known;
        }
        List<String> names = new ArrayList<>();
        Node params = target.get("type_parameters");
        if (params != null) {
            params.parts().forEach(p -> names.add(p.get("name").text));
        }
        Map<String, Ty> env = new HashMap<>();
        for (String name : names) {
            env.put(name, new Ty.Ext(PARAM + name, List.of()));
        }
        for (Base b : bases(target, env, true)) {
            Ty.Inst up = b.decl() == known.decl() ? known : narrow(known, b.decl(), depth + 1);
            if (up == null) {
                continue;
            }
            Map<String, Ty> found = new HashMap<>();
            if (matches(new Ty.Inst(b.decl(), b.args()), up, found)) {
                if (names.isEmpty()) {
                    return new Ty.Inst(target, List.of());
                }
                List<Ty> args =
                        names.stream()
                                .map(n -> found.getOrDefault(n, new Ty.Ext(PARAM + n, List.of())))
                                .toList();
                return new Ty.Inst(target, args);
            }
        }
        return null;
    }

    /** Whether a pattern type with parameter markers matches a concrete type. */
    private static boolean matches(Ty pattern, Ty actual, Map<String, Ty> found) {
        if (pattern instanceof Ty.Ext e && e.name().startsWith(PARAM)) {
            String name = e.name().substring(PARAM.length());
            Ty before = found.get(name);
            if (before == null) {
                found.put(name, actual);
                return true;
            }
            return before.equals(actual);
        }
        if (pattern instanceof Ty.Inst p && actual instanceof Ty.Inst a) {
            return p.decl() == a.decl() && matchesAll(p.args(), a.args(), found);
        }
        if (pattern instanceof Ty.Ext p && actual instanceof Ty.Ext a) {
            return p.name().equals(a.name()) && matchesAll(p.args(), a.args(), found);
        }
        if (pattern instanceof Ty.Union p && actual instanceof Ty.Union a) {
            return p.of().size() == a.of().size() && matchesAll(p.of(), a.of(), found);
        }
        if (pattern instanceof Ty.Tuple p && actual instanceof Ty.Tuple a) {
            return matchesAll(p.of(), a.of(), found);
        }
        return pattern.equals(actual);
    }

    private static boolean matchesAll(List<Ty> pattern, List<Ty> actual, Map<String, Ty> found) {
        if (pattern.size() != actual.size()) {
            return false;
        }
        for (int i = 0; i < pattern.size(); i++) {
            if (!matches(pattern.get(i), actual.get(i), found)) {
                return false;
            }
        }
        return true;
    }

    /** A value as the class or interface it is or extends, with its arguments, or null. */
    Ty.@Nullable Inst as(@Nullable Ty t, Node declaration, int depth) {
        if (!(t instanceof Ty.Inst i) || depth > Types.DEPTH) {
            return null;
        }
        if (i.decl() == declaration) {
            return i;
        }
        for (Base b : bases(i.decl(), WrittenTypes.environment(i.decl(), i.args()), true)) {
            Ty.Inst up = as(new Ty.Inst(b.decl(), b.args()), declaration, depth + 1);
            if (up != null) {
                return up;
            }
        }
        return null;
    }

    private @Nullable Ty memberType(Member m) {
        Node d = m.decls().get(0);
        switch (d.kind) {
            case "method_definition", "method_signature", "abstract_method_signature":
                return d.of("get") == null && d.of("set") == null
                        ? new Ty.Fn(d, m.env())
                        : accessed(m);
            case "pair":
                return types.of(d.get("value"));
            case "shorthand_property_identifier":
                return types.name(d, d.text);
            case "enum_assignment", "property_identifier":
                return new Ty.Inst(m.owner(), List.of());
            case "public_field_definition",
            "property_signature",
            "required_parameter",
            "optional_parameter":
                if (d.get("type") != null) {
                    return types.type(d.get("type"), m.env());
                }
                return types.inClass(
                        d,
                        m.env(),
                        () -> d.get("value") == null ? assigned(m) : types.of(d.get("value")));
            default:
                return null;
        }
    }

    /** What the constructor puts into a field that has neither a type nor a value. */
    private @Nullable Ty assigned(Member field) {
        String name = Scopes.nameText(Scopes.memberName(field.decls().get(0)));
        Ty out = null;
        for (Node c : Scopes.members(field.owner(), "constructor")) {
            for (Node s : c.get("body") == null ? List.<Node>of() : c.get("body").parts()) {
                Node set = s.is("expression_statement") ? s.first() : null;
                if (set != null && set.is("assignment_expression") && sets(set, name)) {
                    out = TyValues.union(out, types.of(set.get("right")));
                }
            }
        }
        return out;
    }

    /** Whether an assignment writes {@code this.name}. */
    private static boolean sets(Node assignment, String name) {
        Node to = assignment.get("left");
        return to.is("member_expression")
                && to.get("object").is("this")
                && to.get("property").text.equals(name);
    }

    /** What accessors stand for: what the getter gives, else what the setter takes. */
    private @Nullable Ty accessed(Member m) {
        Ty taken = null;
        for (Node d : m.decls()) {
            Ty.Fn f = new Ty.Fn(d, m.env());
            Ty given = d.of("get") == null ? null : types.returned(f);
            if (given != null) {
                return given;
            }
            taken = taken == null && d.of("set") != null ? types.parameter(f, 0) : taken;
        }
        return taken;
    }

    /** What iterating or indexing a value gives. */
    @Nullable Ty element(@Nullable Ty t, @Nullable Node index) {
        if (t instanceof Ty.Union u) {
            Ty out = null;
            for (Ty x : u.of()) {
                out = TyValues.union(out, element(x, index));
            }
            return out;
        }
        if (t instanceof Ty.Tuple p) {
            return tupleElement(p, index);
        }
        if (t instanceof Ty.Ext e) {
            return libraryElement(e, index);
        }
        if (t instanceof Ty.Inst i) {
            return instanceElement(i, 0);
        }
        if (t instanceof Ty.Obj o) {
            Node sig = o.node().of("index_signature");
            return sig == null ? null : types.type(sig.get("type"), o.env());
        }
        return null;
    }

    /** What indexing a class or interface gives: its index signature, else an inherited one. */
    private @Nullable Ty instanceElement(Ty.Inst i, int depth) {
        if (depth > Types.DEPTH) {
            return null;
        }
        Map<String, Ty> env = WrittenTypes.environment(i.decl(), i.args());
        Node body = i.decl().get("body");
        Node sig = body == null ? null : body.of("index_signature");
        if (sig != null) {
            Ty given = types.type(sig.get("type"), env);
            if (given != null) {
                return given;
            }
        }
        for (Base b : bases(i.decl(), env, false)) {
            Ty one = instanceElement(new Ty.Inst(b.decl(), b.args()), depth + 1);
            if (one != null) {
                return one;
            }
        }
        return null;
    }

    /** The item at a one-digit index, else any of the items. */
    private static @Nullable Ty tupleElement(Ty.Tuple p, @Nullable Node index) {
        if (index != null && index.is("number") && index.text.matches("\\d")) {
            int at = Integer.parseInt(index.text);
            return at < p.of().size() ? p.of().get(at) : null;
        }
        Ty out = null;
        for (Ty x : p.of()) {
            out = TyValues.union(out, x);
        }
        return out;
    }

    private static @Nullable Ty libraryElement(Ty.Ext e, @Nullable Node index) {
        return switch (e.name()) {
            case "Array",
                    "QueryList",
                    "Set",
                    "Generator",
                    "AsyncGenerator",
                    "Iterable",
                    "IterableIterator" ->
                    e.arg(0);
            case "Record" -> e.arg(1);
            case "Map" -> index == null ? TyValues.tuple(e.arg(0), e.arg(1)) : null;
            default -> null;
        };
    }
}
