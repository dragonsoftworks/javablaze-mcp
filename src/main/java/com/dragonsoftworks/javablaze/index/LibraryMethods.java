package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.model.TExpr.CallOf;
import com.dragonsoftworks.javablaze.model.TExpr.Diamond;
import com.dragonsoftworks.javablaze.model.TExpr.Function;
import com.dragonsoftworks.javablaze.model.TExpr.Implicit;
import com.dragonsoftworks.javablaze.model.TExpr.LambdaParam;
import com.dragonsoftworks.javablaze.model.TExpr.Named;
import com.dragonsoftworks.javablaze.model.TExpr.Unknown;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.IntStream;

/** The library methods a call can mean, by its receiver and by what it hands them. */
final class LibraryMethods {

    private static final String CONSTRUCTOR = "<init>";

    private final TypeScope scope;
    private final WrittenTypes written;
    private final TypeArguments arguments;
    private final Functional functional;
    private final ExpressionTypes values;
    private final Once<Site, List<FMethod>> called;
    private final Map<FType, Map<String, List<FMethod>>> declared = new IdentityHashMap<>();
    private final Map<FMethod, List<@Nullable T>> params = new IdentityHashMap<>();

    LibraryMethods(
            TypeScope scope,
            WrittenTypes written,
            TypeArguments arguments,
            Functional functional,
            ExpressionTypes values,
            Once.Depth depth) {
        this.scope = Objects.requireNonNull(scope);
        this.written = Objects.requireNonNull(written);
        this.arguments = Objects.requireNonNull(arguments);
        this.functional = Objects.requireNonNull(functional);
        this.values = Objects.requireNonNull(values);
        this.called = new Once<>(depth, List.of());
    }

    /** The overloads the call fits, one when its arguments decide; none for no library call. */
    List<FMethod> called(Site s) {
        return called.of(s, this::find);
    }

    private List<FMethod> find(Site s) {
        List<FMethod> fitting = named(s);
        if (fitting.size() < 2 || s.methodRef) {
            return fitting;
        }
        fitting = fitting.stream().filter(m -> takesLambdas(m, s)).toList();
        if (fitting.size() < 2) {
            return fitting;
        }
        List<@Nullable T> args = new ArrayList<>();
        for (TExpr arg : s.args) {
            args.add(arg instanceof Function ? null : only(arg, s));
        }
        List<FMethod> kept = fitting.stream().filter(m -> takes(m, args)).toList();
        return kept.stream()
                .filter(m -> kept.stream().noneMatch(n -> n != m && nearer(n, m, args, s)))
                .toList();
    }

    private @Nullable T only(TExpr e, Site s) {
        List<T> types = values.typeOf(e, s.ctx);
        return types.size() == 1 && !WrittenTypes.allTypeVariables(types, s.ctx.file)
                ? types.get(0)
                : null;
    }

    private List<FMethod> named(Site s) {
        if (s.recv instanceof Implicit) {
            List<FMethod> inherited = inherited(s);
            return inherited.isEmpty() ? imported(s) : inherited;
        }
        List<T> types = values.typeOf(s.recv, s.ctx);
        T on = types.size() == 1 ? types.get(0) : null;
        if (on == null || on.type() == null) {
            return List.of();
        }
        if (CONSTRUCTOR.equals(s.name)) {
            return on.library() == null
                    ? List.of()
                    : LibraryTypes.methods(on.library(), CONSTRUCTOR).stream()
                            .filter(m -> m.arityFits(s.argc))
                            .toList();
        }
        boolean type = values.namesType(s.recv, s.ctx);
        int handed = s.methodRef ? handed(s) : s.argc;
        return declared(on, s.name).stream()
                .filter(m -> type ? onType(m, on, s, handed) : !m.isStatic && m.arityFits(handed))
                .toList();
    }

    /** A static method of the type, or by reference one of an instance: its first argument. */
    private static boolean onType(FMethod m, T on, Site s, int handed) {
        if (m.isStatic) {
            return m.arityFits(handed) && (m.owner == on.library() || !m.owner.isInterface);
        }
        return s.methodRef && (handed < 0 || m.arityFits(handed - 1));
    }

    /** How many values the lambda a reference stands for gets; -1 when unknown. */
    private int handed(Site ref) {
        if (ref.args.isEmpty() || !(ref.args.get(0) instanceof LambdaParam p)) {
            return -1;
        }
        List<T> as = values.typeOf(p.wanted(), ref.ctx);
        FMethod lambda = as.size() == 1 ? functional.method(as.get(0).type()) : null;
        return lambda == null ? -1 : lambda.params.size();
    }

    /** The methods of that name the type has from the library, less the overridden ones. */
    private List<FMethod> declared(T on, String name) {
        return declared.computeIfAbsent(on.type(), t -> new HashMap<>())
                .computeIfAbsent(name, n -> declared(on.type(), n));
    }

    private List<FMethod> declared(FType on, String name) {
        List<FMethod> out = new ArrayList<>();
        arguments.reached(on).stream()
                .filter(t -> t.file.library)
                .flatMap(t -> LibraryTypes.methods(t, name).stream())
                .filter(m -> out.stream().noneMatch(n -> n.owner != m.owner && n.overrides(m)))
                .forEach(out::add);
        return out;
    }

    /** Those a class around the call inherits from a library type. */
    private List<FMethod> inherited(Site s) {
        for (FType t = s.ctx.type; t != null; t = t.outer) {
            List<FMethod> found =
                    t.supers.isEmpty() ? List.of() : declared(new T(t.simple, t), s.name);
            if (!found.isEmpty()) {
                return found.stream().filter(m -> m.arityFits(s.argc)).toList();
            }
        }
        return List.of();
    }

    private List<FMethod> imported(Site s) {
        return scope.libraryOwnersOf(s.name, s.ctx.file).stream()
                .flatMap(t -> declared(new T(t.simple, null, List.of(), t), s.name).stream())
                .filter(m -> m.isStatic && m.arityFits(s.argc))
                .toList();
    }

    /** Whether each lambda has the parameters, and gives back a value or none, as is wanted. */
    private boolean takesLambdas(FMethod m, Site s) {
        for (int i = 0; i < s.args.size(); i++) {
            if (s.args.get(i) instanceof Function f && !takesLambda(param(m, i), f)) {
                return false;
            }
        }
        return true;
    }

    private boolean takesLambda(@Nullable T param, Function f) {
        if (param == null || param.type() == null) {
            return true;
        }
        FMethod wanted = functional.method(param.type());
        if (wanted == null || (f.params() != null && f.params().size() != wanted.params.size())) {
            return false;
        }
        boolean nothing = f.result() instanceof Named n && "void".equals(n.simple());
        return "void".equals(wanted.ret) ? canStandAlone(f.result()) : !nothing;
    }

    /** Whether an expression can be a statement, its value dropped: a call or a new object. */
    private static boolean canStandAlone(TExpr e) {
        return e instanceof CallOf
                || e instanceof Diamond
                || e instanceof Unknown
                || e instanceof Named;
    }

    private boolean takes(FMethod m, List<@Nullable T> args) {
        return IntStream.range(0, args.size()).allMatch(i -> takes(m, i, args));
    }

    private boolean takes(FMethod m, int i, List<@Nullable T> args) {
        T arg = args.get(i);
        T param = param(m, i);
        if (arg == null || param == null || takes(param, arg)) {
            return true;
        }
        return whole(m, i, args) && takes(WrittenTypes.arrayOf(List.of(param)), arg);
    }

    /** Whether an argument can be the array of all that varargs takes. */
    private static boolean whole(FMethod m, int i, List<@Nullable T> args) {
        return m.varargs && args.size() == m.params.size() && i == args.size() - 1;
    }

    /** The type of the parameter that takes the argument, its type variables unknown. */
    private @Nullable T param(FMethod m, int arg) {
        int at = m.paramOf(arg);
        return at < 0 ? null : params.computeIfAbsent(m, this::parameters).get(at);
    }

    private List<@Nullable T> parameters(FMethod m) {
        List<@Nullable T> out = new ArrayList<>();
        for (int i = 0; i < m.params.size(); i++) {
            out.add(written(m, i));
        }
        return out;
    }

    private @Nullable T written(FMethod m, int at) {
        List<T> types = written.declared(m.pathOf(at), m.argsOf(at), m.ctx, Substitution.NONE);
        return types.size() == 1 ? types.get(0) : null;
    }

    /** Whether a value of the type can be passed there, as far as both are known. */
    private boolean takes(T param, @Nullable T arg) {
        if (arg == null || any(param)) {
            return true;
        }
        boolean array = WrittenTypes.ARRAY.equals(arg.simple());
        if (WrittenTypes.ARRAY.equals(param.simple())) {
            return array && takesElements(WrittenTypes.typeArg(param, 0), arg.args().get(0));
        }
        if (array) {
            return false;
        }
        if (Primitives.is(param.simple())) {
            return Primitives.passedAs(arg).contains(param.simple())
                    || (arg.type() == null && !Primitives.is(arg.simple()));
        }
        T value = Primitives.boxed(arg);
        return value == null
                || value.type() == null
                || param.type() == null
                || arguments.viewed(value, param.type()) != null
                || scope.hasOutsideSuper(value.decl());
    }

    private boolean takesElements(@Nullable T param, @Nullable T arg) {
        if (arg == null) {
            return true;
        }
        boolean primitive = Primitives.is(arg.simple());
        if (param == null || any(param)) {
            return !primitive;
        }
        return primitive || Primitives.is(param.simple())
                ? param.simple().equals(arg.simple())
                : takes(param, arg);
    }

    /** A type variable or Object. */
    private static boolean any(T param) {
        return "?".equals(param.simple()) || "Object".equals(param.simple());
    }

    /** Whether the first method is the more specific one for arguments that both take. */
    private boolean nearer(FMethod a, FMethod b, List<@Nullable T> args, Site s) {
        boolean strictly = false;
        for (int i = 0; i < args.size(); i++) {
            T one = passed(a, i, args);
            T other = passed(b, i, args);
            if (one == null || other == null) {
                return false;
            }
            if (one.equals(other)) {
                continue;
            }
            boolean nearer =
                    s.args.get(i) instanceof Function f
                            ? givesMore(one, other, f, s)
                            : args.get(i) != null && !any(one) && takes(other, one);
            if (!nearer) {
                return false;
            }
            strictly = true;
        }
        return strictly || (!a.varargs && b.varargs);
    }

    /** The parameter's type there, as an array where the argument is all that varargs takes. */
    private @Nullable T passed(FMethod m, int i, List<@Nullable T> args) {
        T param = param(m, i);
        T arg = args.get(i);
        if (param == null || arg == null || !whole(m, i, args)) {
            return param;
        }
        T array = WrittenTypes.arrayOf(List.of(param));
        return WrittenTypes.ARRAY.equals(arg.simple()) && takes(array, arg) ? array : param;
    }

    /** A lambda without untyped parameters whose value the first interface takes, not the other. */
    private boolean givesMore(T one, T other, Function f, Site s) {
        FMethod a = functional.method(one.type());
        FMethod b = functional.method(other.type());
        if (a == null || b == null || f.params() == null || f.params().contains(new Unknown())) {
            return false;
        }
        T given = only(f.result(), s);
        return given != null
                && "void".equals(given.simple()) == "void".equals(a.ret)
                && "void".equals(a.ret) != "void".equals(b.ret);
    }
}
