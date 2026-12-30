package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.model.TExpr.Name;
import com.dragonsoftworks.javablaze.model.TExpr.Named;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/** Finds the method of a name on a type, its supertypes and its overloads. */
final class MethodSearch {

    private final SourceIndex index;
    private final TypeScope scope;
    private final FieldTypes fields;
    private final TypeArguments arguments;
    private final ExpressionTypes values;

    MethodSearch(
            SourceIndex index,
            TypeScope scope,
            FieldTypes fields,
            TypeArguments arguments,
            ExpressionTypes values) {
        this.arguments = Objects.requireNonNull(arguments);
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
     * The method of the site's name among these: a fitting arity first; among several, the one Java
     * picks by the argument types; none when the argument types leave several.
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
        if (fitting.size() == 1 || s.args.isEmpty()) {
            return fitting.get(0);
        }
        return choose(fitting, args(s));
    }

    /** One argument's types; empty types means an unknown argument. */
    private record Arg(List<T> types, boolean unknown) {}

    private List<Arg> args(Site s) {
        List<Arg> out = new ArrayList<>();
        for (TExpr a : s.args) {
            List<T> types = new ArrayList<>();
            for (T t : values.typeOf(a, s.ctx)) {
                if (!WrittenTypes.allTypeVariables(List.of(t), s.ctx.file)) {
                    types.add(t);
                }
            }
            out.add(new Arg(types, types.isEmpty()));
        }
        return out;
    }

    /**
     * The overload Java picks for these arguments, by primitive widening, then boxing and unboxing,
     * then varargs; null when several remain.
     */
    private FMethod choose(List<FMethod> fitting, List<Arg> args) {
        if (fitting.isEmpty()) {
            return null;
        }
        for (int phase = 1; phase <= 3; phase++) {
            int at = phase;
            List<FMethod> applicable = fitting.stream().filter(m -> applies(m, args, at)).toList();
            if (!applicable.isEmpty()) {
                return pick(applicable, args, at);
            }
        }
        return fitting.get(0);
    }

    private FMethod pick(List<FMethod> applicable, List<Arg> args, int phase) {
        if (applicable.size() == 1) {
            return applicable.get(0);
        }
        if (args.stream().anyMatch(Arg::unknown)) {
            return null;
        }
        List<FMethod> best =
                applicable.stream()
                        .filter(m ->
                                applicable.stream()
                                        .allMatch(n ->
                                                n == m || moreSpecific(m, n, phase, args.size())))
                        .toList();
        return best.size() == 1 ? best.get(0) : null;
    }

    /** The method among candidates Java picks for the site's arguments, or null when undecided. */
    FMethod select(List<FMethod> candidates, Site s) {
        return choose(candidates, args(s));
    }

    private boolean applies(FMethod m, List<Arg> args, int phase) {
        int argc = args.size();
        if (phase < 3) {
            if (argc != m.params.size()) {
                return false;
            }
            for (int i = 0; i < argc; i++) {
                if (!accepts(args.get(i), paramAt(m, i, phase), phase)) {
                    return false;
                }
            }
            return true;
        }
        if (!m.varargs || argc < m.params.size() - 1) {
            return false;
        }
        for (int i = 0; i < argc; i++) {
            String p = i < m.params.size() - 1 ? m.params.get(i) : varargElement(m);
            if (!accepts(args.get(i), p, 2)) {
                return false;
            }
        }
        return true;
    }

    /** One argument can be passed as that parameter type in this phase. */
    private boolean accepts(Arg arg, String param, int phase) {
        if (arg.unknown() || param == null || param.length() == 1) {
            return true;
        }
        for (T t : arg.types()) {
            if (accepts(t, param, phase)) {
                return true;
            }
        }
        return false;
    }

    private boolean accepts(T t, String param, int phase) {
        if (phase == 1) {
            return strict(t, param);
        }
        return "Object".equals(param) || names(t).contains(param);
    }

    /** A phase-one conversion: primitive widening or reference subtyping, without boxing. */
    private boolean strict(T t, String param) {
        String own = t.simple();
        if (Primitives.is(own)) {
            return Primitives.is(param) && Primitives.passedAs(t).contains(param);
        }
        if (WrittenTypes.ARRAY.equals(own)) {
            return arrayStrict(t, param);
        }
        if (Primitives.is(param) || param.endsWith(WrittenTypes.ARRAY)) {
            return false;
        }
        return "Object".equals(param) || names(t).contains(param);
    }

    private boolean arrayStrict(T t, String param) {
        if ("Object".equals(param) || "Cloneable".equals(param) || "Serializable".equals(param)) {
            return true;
        }
        return param.endsWith(WrittenTypes.ARRAY) && names(t).contains(param);
    }

    /** The parameter that takes argument {@code i} in this phase; varargs the last alone. */
    private static String paramAt(FMethod m, int i, int phase) {
        if (phase == 3 && m.varargs) {
            return i < m.params.size() - 1 ? m.params.get(i) : varargElement(m);
        }
        if (m.varargs && i == m.params.size() - 1) {
            return varargElement(m) + WrittenTypes.ARRAY;
        }
        return m.params.get(i);
    }

    private static String varargElement(FMethod m) {
        String last = m.params.get(m.params.size() - 1);
        return last.endsWith("...") ? last.substring(0, last.length() - 3) : last;
    }

    /** Whether every parameter of m is at least as specific as n's, and one more so. */
    private boolean moreSpecific(FMethod m, FMethod n, int phase, int argc) {
        boolean strict = false;
        for (int i = 0; i < argc; i++) {
            String a = paramAt(m, i, phase);
            String b = paramAt(n, i, phase);
            if (!paramMoreSpecific(a, b, m.ctx)) {
                return false;
            }
            if (!Objects.equals(a, b)) {
                strict = true;
            }
        }
        return strict;
    }

    /** Whether parameter type a is at least as specific as b, for Java's overload choice. */
    private boolean paramMoreSpecific(String a, String b, Ctx ctx) {
        if (Objects.equals(a, b)) {
            return true;
        }
        if (a == null || b == null) {
            return false;
        }
        String one = withoutEllipsis(a);
        String two = withoutEllipsis(b);
        if (one.length() == 1 || two.length() == 1) {
            return one.equals(two);
        }
        if (Primitives.is(one)) {
            return primitiveMoreSpecific(one, two);
        }
        if (Primitives.is(two)) {
            return false;
        }
        if (one.endsWith(WrittenTypes.ARRAY) || two.endsWith(WrittenTypes.ARRAY)) {
            return arrayMoreSpecific(one, two, ctx);
        }
        if ("Object".equals(two)) {
            return true;
        }
        T type = arguments.paramType(one, ctx);
        return type != null && names(type).contains(two);
    }

    private static String withoutEllipsis(String type) {
        return type.endsWith("...") ? type.substring(0, type.length() - 3) : type;
    }

    private boolean primitiveMoreSpecific(String a, String b) {
        if (Primitives.is(b)) {
            return Primitives.passedAs(new T(a, null)).contains(b);
        }
        T box = Primitives.boxed(new T(a, null));
        return box != null && ("Object".equals(b) || names(box).contains(b));
    }

    private boolean arrayMoreSpecific(String a, String b, Ctx ctx) {
        if (!a.endsWith(WrittenTypes.ARRAY)) {
            return false;
        }
        if (!b.endsWith(WrittenTypes.ARRAY)) {
            return "Object".equals(b) || "Cloneable".equals(b) || "Serializable".equals(b);
        }
        String ea = a.substring(0, a.length() - WrittenTypes.ARRAY.length());
        String eb = b.substring(0, b.length() - WrittenTypes.ARRAY.length());
        if (Primitives.is(ea) || Primitives.is(eb)) {
            return ea.equals(eb);
        }
        return paramMoreSpecific(ea, eb, ctx);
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
                        && sigs.add(FMethod.signatureOf(m.params))) {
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
                                                        && matchesParam(m, i, args.get(i).get(0))))
                        .toList();
        return own.size() == 1 ? own : fitting;
    }

    private static boolean matchesParam(FMethod m, int i, String own) {
        String p = m.params.get(i);
        return own.equals(p)
                || own.equals(FMethod.signatureParam(p))
                || (m.varargs && i == m.params.size() - 1 && own.equals(varargElement(m)));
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
        if (!m.varargs && args.size() != m.params.size()) {
            return false;
        }
        for (int i = 0; i < args.size(); i++) {
            boolean varargs = m.varargs && i >= m.params.size() - 1;
            String p = varargs ? varargElement(m) : m.params.get(i);
            List<String> a = args.get(i);
            if (a.isEmpty() || p == null || p.length() == 1 || "Object".equals(p)) {
                continue;
            }
            if (!a.contains(p) && !(varargs && a.contains(varargElement(m) + WrittenTypes.ARRAY))) {
                return false;
            }
        }
        return true;
    }

    List<List<String>> argNames(Site s) {
        List<List<String>> out = new ArrayList<>();
        for (Arg a : args(s)) {
            Set<String> names = new LinkedHashSet<>();
            for (T t : a.types()) {
                names.addAll(names(t));
            }
            out.add(new ArrayList<>(names));
        }
        return out;
    }

    /** The names of the types a value of the type can be passed as, its own first. */
    private List<String> names(T t) {
        if (WrittenTypes.ARRAY.equals(t.simple())) {
            T held = WrittenTypes.typeArg(t, 0);
            return held == null
                    ? List.of()
                    : names(held).stream().map(n -> n + WrittenTypes.ARRAY).toList();
        }
        List<String> passed = Primitives.passedAs(t);
        T box = Primitives.boxed(t);
        if (box == null || box.type() == null) {
            return Stream.concat(Stream.of(t.simple()), named(t.simple())).distinct().toList();
        }
        return passed.isEmpty()
                ? supertypes(box.type())
                : Stream.of(List.of(t.simple()), passed, supertypes(box.type()))
                        .flatMap(List::stream)
                        .distinct()
                        .toList();
    }

    private final Map<FType, List<String>> supertypes = new IdentityHashMap<>();

    private List<String> supertypes(FType type) {
        return supertypes.computeIfAbsent(
                type,
                t ->
                        arguments
                                .lineage(arguments.self(t, Substitution.NONE))
                                .map(T::simple)
                                .distinct()
                                .toList());
    }

    /** The supertypes a library type's own name tells: an exception or a stream class. */
    private static Stream<String> named(String type) {
        if (type.endsWith("Exception") || type.endsWith("Error")) {
            return Stream.of("Exception", "RuntimeException", "Throwable");
        }
        return type.endsWith("InputStream") ? Stream.of("InputStream") : Stream.empty();
    }
}
