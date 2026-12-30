package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.Res;
import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.model.TExpr.Name;
import com.dragonsoftworks.javablaze.model.TExpr.Named;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/** Finds the method of a name on a type, its supertypes and its overloads. */
final class MethodSearch {

    /** The phase of the overload choice that lets arguments fill a varargs parameter. */
    private static final int VARARGS = 3;

    private final TypeScope scope;
    private final FieldTypes fields;
    private final TypeArguments arguments;
    private final ExpressionTypes values;
    private final LambdaFit lambdas;
    private final Overrides overrides;
    private final Visibility visibility;

    MethodSearch(
            TypeScope scope,
            FieldTypes fields,
            TypeArguments arguments,
            ExpressionTypes values,
            Overrides overrides) {
        this.overrides = Objects.requireNonNull(overrides);
        this.arguments = Objects.requireNonNull(arguments);
        this.scope = Objects.requireNonNull(scope);
        this.visibility = new Visibility(scope);
        this.fields = Objects.requireNonNull(fields);
        this.values = Objects.requireNonNull(values);
        this.lambdas = values.lambdaFit();
    }

    /**
     * What Java makes of a call among the methods of its name.
     *
     * @param first the method the call is shown as: a call of an overload that is not known is
     *     still a call
     * @param left the overloads the arguments leave open; none when none takes that many
     */
    record Choice(FMethod first, List<FMethod> left) {

        Res as(String how) {
            return new Res(List.of(first), how, left);
        }
    }

    /** The method of the name on the type, its supertypes' overloads included. */
    @Nullable Choice onType(FType t, Site s) {
        return choice("<init>".equals(s.name) ? t.methods : methodsIn(t, s.name), s);
    }

    /** The method the site names among those of several types, which may each have overloads. */
    @Nullable Choice onTypes(List<FType> types, Site s) {
        return choice(types.stream().flatMap(t -> methodsIn(t, s.name).stream()).toList(), s);
    }

    /** The choice among the methods of the site's name; null when there is none. */
    private @Nullable Choice choice(List<FMethod> methods, Site s) {
        FMethod only = handed(methods, s);
        if (only != null) {
            return new Choice(only, List.of(only));
        }
        List<FMethod> named = methods.stream().filter(m -> m.name.equals(s.name)).toList();
        if (named.isEmpty()) {
            return null;
        }
        List<FMethod> taking = named.stream().filter(m -> m.arityFits(s.argc)).toList();
        if (taking.isEmpty()) {
            return new Choice(named.get(0), List.of());
        }
        List<FMethod> seen = taking.stream().filter(m -> visibility.visible(m, s)).toList();
        List<FMethod> fitting = seen.isEmpty() ? taking : seen;
        List<FMethod> left =
                fitting.size() == 1 || (s.args.isEmpty() && noReferenceArgs(s))
                        ? fitting
                        : left(fitting, s);
        return new Choice(left.get(0), left);
    }

    /**
     * One argument's types; empty types means an unknown argument, nil the null literal, lambda the
     * functional shape of a lambda written there.
     */
    private record Arg(List<T> types, boolean unknown, boolean nil, LambdaFit.Shape lambda) {

        boolean outsideConstant() {
            return types.contains(WrittenTypes.OUTSIDE_CONSTANT);
        }
    }

    /** Whether a reference has no expected functional type to tell the arguments it hands. */
    private boolean noReferenceArgs(Site s) {
        return s.methodRef && referenceArgs(s).isEmpty();
    }

    /**
     * The arguments a reference hands its method, from the functional interface expected there;
     * empty when that is not known. A {@code Type::method} keeps its receiver as the first one.
     */
    private Optional<List<Arg>> referenceArgs(Site s) {
        if (!s.methodRef || s.wanted == null) {
            return Optional.empty();
        }
        return values.functionalParams(s.wanted, s.ctx).map(params -> referenceArgs(params, s));
    }

    private List<Arg> referenceArgs(List<List<T>> params, Site s) {
        List<Arg> out = new ArrayList<>();
        for (List<T> handed : params) {
            List<T> types = new ArrayList<>();
            for (T t : handed) {
                if (!WrittenTypes.allTypeVariables(List.of(t), s.ctx.file)) {
                    types.add(t);
                }
            }
            out.add(new Arg(types, types.isEmpty(), false, null));
        }
        return out;
    }

    /** The arguments the method takes at the site: a reference's drop their receiver if unbound. */
    private List<Arg> argsFor(Site s, FMethod m) {
        return referenceArgs(s)
                .map(args -> unbound(s, m) && !args.isEmpty() ? args.subList(1, args.size()) : args)
                .orElseGet(() -> args(s));
    }

    private List<Arg> args(Site s) {
        List<Arg> out = new ArrayList<>();
        for (TExpr a : s.args) {
            if (a instanceof TExpr.Null) {
                out.add(new Arg(List.of(), false, true, null));
                continue;
            }
            if (a instanceof TExpr.Function f) {
                out.add(new Arg(List.of(), false, false, lambdas.shape(f, s.ctx)));
                continue;
            }
            List<T> types = new ArrayList<>();
            for (T t : values.typeOf(a, s.ctx)) {
                if (!WrittenTypes.allTypeVariables(List.of(t), s.ctx.file)) {
                    types.add(t);
                }
            }
            out.add(new Arg(types, types.isEmpty(), false, null));
        }
        return out;
    }

    /**
     * The overload Java picks for these arguments, by primitive widening, then boxing and unboxing,
     * then varargs; several when the arguments leave them open or fit none.
     */
    private List<FMethod> left(List<FMethod> taking, Site s) {
        List<FMethod> possible = taking.stream().filter(m -> mayApply(m, argsFor(s, m))).toList();
        List<FMethod> fitting = possible.isEmpty() ? taking : possible;
        if (fitting.size() == 1
                || fitting.stream()
                        .anyMatch(m -> argsFor(s, m).stream().anyMatch(Arg::outsideConstant))) {
            return fitting;
        }
        for (int phase = 1; phase <= VARARGS; phase++) {
            int at = phase;
            List<FMethod> kept =
                    fitting.stream().filter(m -> applies(m, argsFor(s, m), at)).toList();
            if (!kept.isEmpty()) {
                return mostSpecific(kept, s, phase);
            }
        }
        return fitting;
    }

    private List<FMethod> mostSpecific(List<FMethod> kept, Site s, int phase) {
        if (kept.size() == 1
                || kept.stream().anyMatch(m -> argsFor(s, m).stream().anyMatch(Arg::unknown))) {
            return kept;
        }
        List<FMethod> best =
                kept.stream()
                        .filter(m ->
                                kept.stream().allMatch(n -> n == m || moreSpecific(m, n, phase, s)))
                        .toList();
        return best.size() == 1 ? best : kept;
    }

    private boolean applies(FMethod m, List<Arg> args, int phase) {
        return fits(m, args, phase, false);
    }

    /** Whether Java can apply the method, were the unknown supertypes of the arguments right. */
    private boolean mayApply(FMethod m, List<Arg> args) {
        return fits(m, args, VARARGS - 1, true) || fits(m, args, VARARGS, true);
    }

    private boolean fits(FMethod m, List<Arg> args, int phase, boolean guess) {
        int argc = args.size();
        boolean spread = phase == VARARGS;
        boolean fits = spread ? m.varargs && argc >= m.params.size() - 1 : argc == m.params.size();
        // arguments that fill a varargs parameter may be boxed too
        int as = spread ? VARARGS - 1 : phase;
        return fits
                && IntStream.range(0, argc)
                        .allMatch(i -> {
                            String param = paramAt(m, i, phase);
                            return accepts(m, args.get(i), param, as)
                                    || guess && mayAccept(m, args.get(i), param);
                        });
    }

    /**
     * Whether the argument may be of the parameter's type by a supertype that is not known. That is
     * never a type of the project: what comes from outside cannot name one.
     */
    private boolean mayAccept(FMethod m, Arg arg, String param) {
        T type = arguments.paramType(withoutEllipsis(param).replace("[]", ""), m.ctx);
        if (type != null && type.decl() != null) {
            return false;
        }
        return arg.outsideConstant()
                || !Primitives.is(param)
                        && !"String".equals(param)
                        && !param.endsWith(WrittenTypes.ARRAY)
                        && arg.types().stream().anyMatch(this::hasUnknownSuper);
    }

    private boolean hasUnknownSuper(T t) {
        return t.decl() != null
                ? scope.hasUnknownSuper(t.decl())
                : t.library() == null
                        && !Primitives.is(t.simple())
                        && !WrittenTypes.ARRAY.equals(t.simple());
    }

    /** One argument can be passed as that parameter type in this phase. */
    private boolean accepts(FMethod m, Arg arg, String param, int phase) {
        if (arg.lambda() != null) {
            return param == null
                    || isVariable(withoutEllipsis(param), m)
                    || lambdas.fits(arg.lambda(), withoutEllipsis(param), m.ctx);
        }
        if (param != null && declares(m, withoutEllipsis(param))) {
            List<String> bounds = bounds(m, param);
            return bounds.stream().allMatch(b -> acceptsType(arg, b, phase));
        }
        return acceptsType(arg, param, phase);
    }

    private boolean acceptsType(Arg arg, String param, int phase) {
        if (arg.unknown() || param == null || param.length() == 1) {
            return true;
        }
        if (arg.nil()) {
            return !Primitives.is(param);
        }
        for (T t : arg.types()) {
            if (accepts(t, param, phase)) {
                return true;
            }
        }
        return false;
    }

    private boolean accepts(T t, String param, int phase) {
        // an array has no box: its elements are never boxed one by one
        if (phase == 1 || WrittenTypes.ARRAY.equals(t.simple())) {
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
        if (!param.endsWith(WrittenTypes.ARRAY)) {
            return false;
        }
        String elem = param.substring(0, param.length() - WrittenTypes.ARRAY.length());
        T held = WrittenTypes.typeArg(t, 0);
        if (held == null || Primitives.is(held.simple())) {
            return held == null || held.simple().equals(elem);
        }
        // a type variable holds any reference
        return elem.length() == 1 || strict(held, elem);
    }

    /** The parameter that takes argument {@code i} in this phase; varargs the last alone. */
    private static String paramAt(FMethod m, int i, int phase) {
        if (phase == VARARGS && m.varargs) {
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
    private boolean moreSpecific(FMethod m, FMethod n, int phase, Site s) {
        List<Arg> args = argsFor(s, m);
        int argc = Math.min(args.size(), argsFor(s, n).size());
        // with no argument for the varargs parameter its type still counts
        int compared = phase == VARARGS && n.params.size() == argc + 1 ? argc + 1 : argc;
        boolean strict = false;
        for (int i = 0; i < compared; i++) {
            String a = paramAt(m, i, phase);
            String b = paramAt(n, i, phase);
            LambdaFit.Shape lambda = i < argc ? args.get(i).lambda() : null;
            if (!passedNearer(lambda, a, m, b, n)) {
                return false;
            }
            if (!passedNearer(lambda, b, n, a, m)) {
                strict = true;
            }
        }
        return strict;
    }

    /** Whether a, a parameter type of m, is as near as b of n; a lambda tells its interfaces. */
    private boolean passedNearer(
            LambdaFit.@Nullable Shape lambda, String a, FMethod m, String b, FMethod n) {
        return paramMoreSpecific(a, b, m, n)
                || lambda != null
                        && a != null
                        && b != null
                        && lambdas.nearer(lambda, a, m.ctx, b, n.ctx);
    }

    /** Whether parameter type a is at least as specific as b, for Java's overload choice. */
    private boolean paramMoreSpecific(String a, String b, FMethod m, FMethod n) {
        if (a == null || b == null) {
            return a == null && b == null;
        }
        String one = withoutEllipsis(a);
        String two = withoutEllipsis(b);
        boolean varOne = isVariable(one, m);
        boolean varTwo = isVariable(two, n);
        if (varOne || varTwo) {
            return variableMoreSpecific(one, varOne, m, two, varTwo, n);
        }
        if (one.equals(two)) {
            return true;
        }
        if (Primitives.is(one)) {
            return primitiveMoreSpecific(one, two);
        }
        if (Primitives.is(two)) {
            return false;
        }
        if (one.endsWith(WrittenTypes.ARRAY) || two.endsWith(WrittenTypes.ARRAY)) {
            return arrayMoreSpecific(one, two, m, n);
        }
        if ("Object".equals(two)) {
            return true;
        }
        T type = arguments.paramType(one, m.ctx);
        return type != null && names(type).contains(two);
    }

    private boolean isVariable(String type, FMethod m) {
        return declares(m, type) || type.length() == 1;
    }

    private static boolean declares(FMethod m, String written) {
        String name = written.replace("...", "").replace("[]", "");
        if (m == null) {
            return false;
        }
        if (m.typeParams.containsKey(name)) {
            return true;
        }
        for (FType t = m.owner; t != null; t = t.outer) {
            if (t.typeParams.containsKey(name)) {
                return true;
            }
        }
        return false;
    }

    private boolean variableMoreSpecific(
            String one, boolean varOne, FMethod m, String two, boolean varTwo, FMethod n) {
        if (varOne && varTwo) {
            if (!one.equals(two) || !bounds(m, one).equals(bounds(n, two))) {
                return bounds(m, one).stream()
                        .allMatch(x ->
                                bounds(n, two).stream()
                                        .anyMatch(y -> paramMoreSpecific(x, y, m, n)));
            }
            return true;
        }
        if (varOne) {
            return bounds(m, one).stream().anyMatch(x -> paramMoreSpecific(x, two, m, n));
        }
        return bounds(n, two).stream().allMatch(y -> paramMoreSpecific(one, y, m, n));
    }

    private List<String> bounds(FMethod m, String written) {
        List<String> declared = declaredBounds(m, written);
        if (declared.isEmpty()) {
            return List.of("Object");
        }
        return declared.stream().map(b -> b.substring(b.lastIndexOf('.') + 1)).toList();
    }

    private static List<String> declaredBounds(FMethod m, String written) {
        String name = written.replace("...", "").replace("[]", "");
        if (m == null) {
            return List.of();
        }
        if (m.typeParams.containsKey(name)) {
            List<String> found = m.typeParams.get(name);
            return found == null ? List.of() : found;
        }
        for (FType t = m.owner; t != null; t = t.outer) {
            if (t.typeParams.containsKey(name)) {
                List<String> found = t.typeParams.get(name);
                return found == null ? List.of() : found;
            }
        }
        return List.of();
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

    private boolean arrayMoreSpecific(String a, String b, FMethod m, FMethod n) {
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
        return paramMoreSpecific(ea, eb, m, n);
    }

    /** Methods named so in a type's hierarchy, without those another of them overrides. */
    private List<FMethod> methodsIn(FType t, String name) {
        List<FMethod> out = new ArrayList<>();
        Set<String> sigs = new HashSet<>();
        for (FType a : scope.ancestry(t)) {
            for (FMethod m : a.methods) {
                if (m.name.equals(name)
                        && sigs.add(FMethod.signatureOf(m))
                        && out.stream().noneMatch(x -> overrides.overrides(x, m))) {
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
                && !"<init>".equals(m.name)
                && (s.recv instanceof Named
                        || (s.recv instanceof Name n
                                && !LocalScopes.is(s.ctx, n.id(), n.pos())
                                && fields.fieldOwner(n.id(), s.ctx) == null
                                && !scope.typeInScope(n.id(), s.ctx.file, s.ctx.type).isEmpty()));
    }

    /** The only one of these the reference's lambda can call, or null. */
    private FMethod handed(List<FMethod> methods, Site s) {
        if (!s.methodRef) {
            return null;
        }
        List<Arg> args = referenceArgs(s).orElseGet(() -> args(s));
        if (args.isEmpty()) {
            return null;
        }
        List<List<String>> names = argNames(args);
        if (names.get(0).isEmpty()) {
            return null;
        }
        List<FMethod> kept =
                exact(
                        methods.stream()
                                .filter(m ->
                                        m.name.equals(s.name) && !unbound(s, m) && takes(m, names))
                                .toList(),
                        names);
        return kept.size() == 1 ? kept.get(0) : null;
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

    private List<List<String>> argNames(List<Arg> args) {
        List<List<String>> out = new ArrayList<>();
        for (Arg a : args) {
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
            if (held == null) {
                return List.of();
            }
            Stream<String> elems =
                    Primitives.is(held.simple())
                            ? Stream.of(held.simple())
                            : Stream.concat(names(held).stream(), Stream.of("Object"));
            return elems.map(n -> n + WrittenTypes.ARRAY).distinct().toList();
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

    /** The supertypes a library type's own name tells: an exception, an error or a stream. */
    private static Stream<String> named(String type) {
        if (type.endsWith("Error")) {
            return Stream.of("Error", "Throwable");
        }
        if (type.endsWith("Exception")) {
            return Stream.of("Exception", "RuntimeException", "Throwable");
        }
        return type.endsWith("InputStream") ? Stream.of("InputStream") : Stream.empty();
    }
}
