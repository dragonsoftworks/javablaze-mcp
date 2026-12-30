package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.model.TExpr.Name;
import com.dragonsoftworks.javablaze.model.TExpr.Named;
import com.dragonsoftworks.javablaze.rules.JdkLambdas;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.IntStream;

/** Finds the method of a name on a type, its supertypes and its overloads. */
final class MethodSearch {

    private final SourceIndex index;
    private final TypeScope scope;
    private final FieldTypes fields;
    private final ExpressionTypes values;

    MethodSearch(SourceIndex index, TypeScope scope, FieldTypes fields, ExpressionTypes values) {
        this.index = Objects.requireNonNull(index);
        this.scope = Objects.requireNonNull(scope);
        this.fields = Objects.requireNonNull(fields);
        this.values = Objects.requireNonNull(values);
    }

    /** The type's own method, else the nearest declaration in its supertypes. */
    FMethod onType(FType t, Site s, int depth) {
        FMethod best = nearest(t.methods, s);
        if ("<init>".equals(s.name)) {
            return best;
        }
        return best != null ? best : inherited(t, s);
    }

    /**
     * The method of the site's name among these: a fitting arity first; among several, the one the
     * known argument types pick when they pick exactly one, else the first.
     */
    private FMethod nearest(List<FMethod> methods, Site s) {
        FMethod only = handed(methods, s);
        if (only != null) {
            return only;
        }
        FMethod first = null;
        List<FMethod> fitting = new ArrayList<>();
        for (FMethod m : methods) {
            if (!m.name.equals(s.name)) {
                continue;
            }
            if (first == null) {
                first = m;
            }
            if (m.arityFits(s.argc)) {
                fitting.add(m);
            }
        }
        if (fitting.isEmpty()) {
            return first;
        }
        if (fitting.size() > 1 && !s.args.isEmpty()) {
            List<List<String>> names = argNames(s);
            List<FMethod> kept =
                    exact(fitting.stream().filter(m -> fits(m, names)).toList(), names);
            if (kept.size() == 1) {
                return kept.get(0);
            }
        }
        return fitting.get(0);
    }

    /** The nearest resolved ancestor's method of that name: exact where the supertypes resolve. */
    private FMethod inherited(FType t, Site s) {
        List<FType> up = scope.ancestry(t);
        for (FType a : up.subList(Math.min(1, up.size()), up.size())) {
            FMethod best = nearest(a.methods, s);
            if (best != null) {
                return best;
            }
        }
        return null;
    }

    /**
     * resolveMethodOnType: methods named so on any type of that simple name, call-site file first;
     * none = the supertypes of those types by simple name, to depth 4.
     */
    FMethod onName(String type, Site s, int depth, Set<String> tried) {
        FMethod first = sameNamed(type, s);
        if (first != null || depth >= 4) {
            return first;
        }
        for (FType t : index.types(type)) {
            for (String sup : t.supers) {
                if (sup != null && tried.add(sup)) {
                    FMethod m = onName(sup, s, depth + 1, tried);
                    if (m != null) {
                        return m;
                    }
                }
            }
        }
        return null;
    }

    /** A method of that name on a type of that simple name, the call-site file's own first. */
    private FMethod sameNamed(String type, Site s) {
        FMethod first = null;
        for (FMethod m : index.methodsByName.getOrDefault(s.name, List.of())) {
            if (!m.owner.simple.equals(type)) {
                continue;
            }
            if (m.owner.file == s.ctx.file) {
                return m;
            }
            if (first == null) {
                first = m;
            }
        }
        return first;
    }

    /** Methods named so in a type's hierarchy, nearest declaration per signature. */
    List<FMethod> methodsIn(FType t, String name, int argc) {
        List<FMethod> out = new ArrayList<>();
        Set<String> sigs = new LinkedHashSet<>();
        for (FType a : scope.ancestry(t)) {
            for (FMethod m : a.methods) {
                if (m.name.equals(name)
                        && m.arityFits(argc)
                        && sigs.add(String.join(",", m.params))) {
                    out.add(m);
                }
            }
        }
        return out;
    }

    /**
     * Among several fitting overloads, the only one declaring each argument's own type, else all.
     */
    static List<FMethod> exact(List<FMethod> fitting, List<List<String>> args) {
        List<FMethod> own =
                fitting.stream()
                        .filter(m -> m.params.size() == args.size())
                        .filter(m ->
                                IntStream.range(0, args.size())
                                        .allMatch(i ->
                                                !args.get(i).isEmpty()
                                                        && args.get(i)
                                                                .get(0)
                                                                .equals(m.params.get(i))))
                        .toList();
        return own.size() == 1 ? own : fitting;
    }

    /** Whether the lambda's types alone give a reference this method's parameters. */
    static boolean takes(FMethod m, List<List<String>> lambda) {
        return m.params.size() == lambda.size() && fits(m, lambda);
    }

    /**
     * Whether a reference is written on a type, as {@code Type::method}, and names an instance
     * method: the lambda's first argument is then the receiver, so its types pick no parameters.
     */
    boolean unbound(Site s, FMethod m) {
        return !m.isStatic
                && (s.recv instanceof Named
                        || (s.recv instanceof Name n
                                && !LocalScopes.is(s.ctx, n.id(), n.pos())
                                && fields.fieldOwner(n.id(), s.ctx) == null
                                && !scope.typeInScope(n.id(), s.ctx.file, s.ctx.type).isEmpty()));
    }

    /** The only one of these the reference's lambda can call, or null. */
    private FMethod handed(List<FMethod> methods, Site s) {
        if (!s.methodRef || s.args.isEmpty()) {
            return null;
        }
        List<List<String>> names = argNames(s);
        if (names.get(0).isEmpty()) {
            return null;
        }
        List<FMethod> kept =
                exact(
                        methods.stream()
                                .filter(m -> m.name.equals(s.name) && takes(m, names))
                                .toList(),
                        names);
        return kept.size() == 1 && !unbound(s, kept.get(0)) ? kept.get(0) : null;
    }

    static boolean fits(FMethod m, List<List<String>> args) {
        for (int i = 0; i < args.size() && i < m.params.size(); i++) {
            String p = m.params.get(i);
            List<String> a = args.get(i);
            if (a.isEmpty() || p == null || p.length() == 1 || "Object".equals(p)) {
                continue;
            }
            if (!a.contains(p)) {
                return false;
            }
        }
        return true;
    }

    List<List<String>> argNames(Site s) {
        List<List<String>> argNames = new ArrayList<>();
        for (TExpr a : s.args) {
            Set<String> names = new LinkedHashSet<>();
            for (T t : values.typeOf(a, s.ctx)) {
                // a type variable says nothing about the argument
                if (WrittenTypes.allTypeVariables(List.of(t), s.ctx.file)) {
                    continue;
                }
                names.add(t.simple());
                if (t.decl() == null) {
                    names.addAll(JdkLambdas.namedSupertypes(t.simple()));
                } else {
                    scope.ancestry(t.decl()).forEach(x -> names.add(x.simple));
                }
            }
            argNames.add(new ArrayList<>(names));
        }
        return argNames;
    }
}
