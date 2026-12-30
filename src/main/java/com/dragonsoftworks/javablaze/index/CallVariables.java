package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.model.TExpr.CallOf;
import com.dragonsoftworks.javablaze.model.TExpr.Function;
import com.dragonsoftworks.javablaze.model.TExpr.Implicit;
import com.dragonsoftworks.javablaze.model.TExpr.Taken;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * What the type variables of a called method and of its class stand for in one call, of a source
 * method and of a library's alike.
 */
final class CallVariables {

    private static final int NO_ARGUMENT = -1;

    private final WrittenTypes written;
    private final TypeArguments arguments;
    private final Functional functional;
    private final ExpressionTypes values;
    private final Once<Variable, Optional<T>> told;

    CallVariables(
            WrittenTypes written,
            TypeArguments arguments,
            Functional functional,
            ExpressionTypes values,
            Once.Depth depth) {
        this.written = Objects.requireNonNull(written);
        this.arguments = Objects.requireNonNull(arguments);
        this.functional = Objects.requireNonNull(functional);
        this.values = Objects.requireNonNull(values);
        this.told = new Once<>(depth, Optional.empty());
    }

    /** A type variable of a method in one call; {@code asked} is the argument it is read for. */
    private record Variable(FMethod method, String name, Site site, int asked) {}

    /** What an argument tells of a variable. */
    private interface Part {
        @Nullable T of(T pattern, TExpr arg, Site site);
    }

    /** The variables read from the receiver, from every argument, and from what is expected. */
    Substitution in(FMethod m, Site site) {
        return known(m, site, NO_ARGUMENT);
    }

    /**
     * The variables that decide the type of one argument: read from the others, else from the type
     * expected of the result. What a lambda gives back comes last, for its parameters are typed
     * first.
     */
    Substitution beside(FMethod m, Taken at) {
        return known(m, at.call(), at.arg());
    }

    private Substitution known(FMethod m, Site site, int asked) {
        return name -> {
            boolean ofClass = TypeArguments.variables(m.owner).contains(name);
            if (m.typeParams.containsKey(name) || (ofClass && "<init>".equals(m.name))) {
                T found = told.of(new Variable(m, name, site, asked), this::read).orElse(null);
                return found == null && m.owner.file.library ? boundOfClass(m, name, site) : found;
            }
            return ofClass ? receiver(m.owner, site).of(name) : null;
        };
    }

    /** What {@code S extends T} is when nothing tells S: the receiver's T. */
    private @Nullable T boundOfClass(FMethod m, String name, Site site) {
        List<String> bounds = m.typeParams.get(name);
        String bound = bounds == null || bounds.isEmpty() ? null : bounds.get(0);
        return bound != null && TypeArguments.variables(m.owner).contains(bound)
                ? receiver(m.owner, site).of(bound)
                : null;
    }

    private Optional<T> read(Variable v) {
        T written = explicit(v);
        T found = written == null ? inferred(v) : written;
        T boxed = found == null ? null : Primitives.boxed(found);
        return Optional.ofNullable(boxed == null ? null : bounded(boxed, v));
    }

    /** The type argument written before the method's name. */
    private @Nullable T explicit(Variable v) {
        int at = new ArrayList<>(v.method.typeParams.keySet()).indexOf(v.name);
        Site s = v.site;
        return at < 0 || at >= s.typeArgs.size()
                ? null
                : written.argument(
                        s.typeArgs.get(at),
                        s.ctx.method,
                        s.ctx.file,
                        s.ctx.type,
                        Substitution.NONE);
    }

    private @Nullable T inferred(Variable v) {
        T given = given(v, this::ofValue);
        if (given == null) {
            given = given(v, this::ofParameters);
        }
        if (given == null && v.asked == NO_ARGUMENT) {
            given = given(v, this::ofResult);
        }
        if (given == null) {
            given = expected(v);
        }
        return given == null && v.asked != NO_ARGUMENT ? given(v, this::ofResult) : given;
    }

    /** A class without type arguments given for {@code C extends Collection<T>} holds a T. */
    private T bounded(T found, Variable v) {
        List<String> bounds = v.method.typeParams.get(v.name);
        if (bounds == null || !TypeArguments.lacksArguments(found)) {
            return found;
        }
        for (String bound : bounds) {
            if (bound != null && bound.contains("<")) {
                Substitution others = known(v.method, v.site, v.asked);
                return arguments.filled(
                        found,
                        written.argument(
                                bound, v.method, v.method.ctx.file, v.method.owner, others));
            }
        }
        return found;
    }

    /** What the type expected of the call's result says the variable is. */
    private @Nullable T expected(Variable v) {
        Site site = v.site;
        T wanted = site.wanted == null ? null : only(values.typeOf(site.wanted, site.ctx), site);
        if (wanted == null || "Object".equals(wanted.simple())) {
            return null;
        }
        FMethod m = v.method;
        T made =
                "<init>".equals(m.name)
                        ? arguments.self(m.owner, TypeArguments.wanted(v.name))
                        : pattern(m.ret, m.retArgs, v);
        if (made == null || wanted.type() == null) {
            return arguments.read(made, wanted);
        }
        T as = arguments.viewed(made, wanted.type());
        return arguments.read(as == null ? made : as, wanted);
    }

    /** What the variables of the class stand for in the one receiver that has the member. */
    private Substitution receiver(FType owner, Site site) {
        if (site.recv instanceof Implicit) {
            for (FType t = site.ctx.type; t != null; t = t.outer) {
                T as = arguments.viewed(new T(t.simple, t), owner);
                if (as != null) {
                    return TypeArguments.bound(as);
                }
            }
            return Substitution.NONE;
        }
        // List::stream is called on the first value its lambda gets
        boolean first =
                site.methodRef && !site.args.isEmpty() && values.namesType(site.recv, site.ctx);
        List<T> held =
                values.typeOf(first ? site.args.get(0) : site.recv, site.ctx).stream()
                        .map(t -> arguments.viewed(t, owner))
                        .filter(Objects::nonNull)
                        .toList();
        return held.size() == 1 ? TypeArguments.bound(held.get(0)) : Substitution.NONE;
    }

    /** The one type the arguments agree on: the widest given. Null when none or no one is. */
    private @Nullable T given(Variable v, Part part) {
        FMethod m = v.method;
        Site site = v.site;
        T all = null;
        boolean onFirst = site.methodRef && !m.isStatic && values.namesType(site.recv, site.ctx);
        for (int i = 0; i < (onFirst ? 0 : site.args.size()); i++) {
            T one = i == v.asked ? null : told(v, i, part);
            if (one == null) {
                continue;
            }
            all = all == null ? one : joined(all, one);
            if (all == null) {
                return null;
            }
        }
        return all;
    }

    /** What one argument tells, itself the array of all that varargs takes or a value of it. */
    private @Nullable T told(Variable v, int at, Part part) {
        FMethod m = v.method;
        Site site = v.site;
        int param = m.paramOf(at);
        if (param < 0 || !mentions(m, param, v.name)) {
            return null;
        }
        T pattern = pattern(m.pathOf(param), m.argsOf(param), v);
        if (!TypeArguments.asks(pattern)) {
            return null;
        }
        TExpr arg = site.args.get(at);
        boolean whole = m.varargs && at == m.params.size() - 1 && site.args.size() == at + 1;
        T array = whole ? part.of(WrittenTypes.arrayOf(List.of(pattern)), arg, site) : null;
        return array == null ? part.of(pattern, arg, site) : array;
    }

    private static boolean mentions(FMethod m, int param, String name) {
        String type = m.params.get(param);
        return type != null
                && (type.startsWith(name)
                        || m.argsOf(param).stream().anyMatch(a -> a != null && a.contains(name)));
    }

    /** The wider of two types, or their common one without what they disagree on. */
    private @Nullable T joined(T a, T b) {
        if (a.equals(b)) {
            return a;
        }
        if (a.type() == null || b.type() == null) {
            return null;
        }
        if (a.type() == b.type()) {
            return b.args().isEmpty() ? a : a.args().isEmpty() ? b : common(a, b);
        }
        if (arguments.viewed(a, b.type()) != null) {
            return b;
        }
        return arguments.viewed(b, a.type()) != null ? a : null;
    }

    /** One type with the arguments that two uses of it agree on. */
    private static T common(T a, T b) {
        List<T> args = new ArrayList<>();
        for (int i = 0; i < a.args().size(); i++) {
            T one = WrittenTypes.typeArg(a, i);
            T other = WrittenTypes.typeArg(b, i);
            args.add(one == null ? other : other == null || one.equals(other) ? one : null);
        }
        return a.with(args);
    }

    /** A written type of the method, the variable asked for marked in it. */
    private @Nullable T pattern(@Nullable String name, List<String> args, Variable v) {
        if (name == null) {
            return null;
        }
        List<T> types = written.declared(name, args, v.method.ctx, TypeArguments.wanted(v.name));
        return types.size() == 1 ? types.get(0) : null;
    }

    private @Nullable T ofValue(T pattern, TExpr arg, Site site) {
        return arg instanceof Function
                ? null
                : arguments.read(pattern, only(values.typeOf(arg, site.ctx), site));
    }

    private static @Nullable T only(List<T> types, Site site) {
        return types.size() == 1 && !WrittenTypes.allTypeVariables(types, site.ctx.file)
                ? types.get(0)
                : null;
    }

    /** What the types written on a lambda's parameters say, or the type a reference names. */
    private @Nullable T ofParameters(T pattern, TExpr arg, Site site) {
        if (!(arg instanceof Function f)) {
            return null;
        }
        if (f.params() == null) {
            T on = f.result() instanceof CallOf c ? receiverOf(c.site()) : null;
            return on == null ? null : arguments.read(functional.parameter(pattern, 0), on);
        }
        for (int i = 0; i < f.params().size(); i++) {
            T typed = only(values.typeOf(f.params().get(i), site.ctx), site);
            T found = arguments.read(functional.parameter(pattern, i), typed);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** The type whose instance method {@code Type::method} names; null for another reference. */
    private @Nullable T receiverOf(Site ref) {
        if (!values.namesType(ref.recv, ref.ctx) || !values.namesInstanceMethod(ref)) {
            return null;
        }
        T on = only(values.typeOf(ref.recv, ref.ctx), ref);
        return on == null || TypeArguments.lacksArguments(on) ? null : on;
    }

    private @Nullable T ofResult(T pattern, TExpr arg, Site site) {
        if (!(arg instanceof Function f)) {
            return null;
        }
        T wanted = functional.result(pattern);
        return TypeArguments.asks(wanted)
                ? arguments.read(wanted, only(values.typeOf(f.result(), site.ctx), site))
                : null;
    }
}
