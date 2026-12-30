package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FType;

import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/** Carries the type arguments of a value up to the supertype that declares a member. */
final class TypeArguments {

    private final TypeScope scope;
    private final WrittenTypes written;

    TypeArguments(TypeScope scope, WrittenTypes written) {
        this.scope = Objects.requireNonNull(scope);
        this.written = Objects.requireNonNull(written);
    }

    /** What the type variables of {@code owner}, the value's type or a supertype, stand for. */
    Substitution of(T value, FType owner) {
        T as = variables(owner).isEmpty() ? null : viewed(value, owner);
        return as == null ? Substitution.NONE : bound(as);
    }

    /** The type variables in scope of a type: those of its non-static enclosing types first. */
    static List<String> variables(FType type) {
        List<String> out = new ArrayList<>();
        addVariables(type, out);
        return out;
    }

    private static void addVariables(FType type, List<String> out) {
        if (type == null) {
            return;
        }
        if (type.outer != null && !type.isStatic) {
            addVariables(type.outer, out);
        }
        out.addAll(type.typeParams.keySet());
    }

    private static List<String> outerVariables(FType type) {
        List<String> out = new ArrayList<>();
        if (type.outer != null && !type.isStatic) {
            addVariables(type.outer, out);
        }
        return out;
    }

    /** The one type a written parameter type names there, or null. */
    @Nullable T paramType(String name, Ctx ctx) {
        if (name == null) {
            return null;
        }
        List<T> types = written.declared(name, List.of(), ctx, Substitution.NONE);
        return types.size() == 1 ? types.get(0) : null;
    }

    /** The value as {@code type}, its own or a supertype; null when it is no such thing. */
    @Nullable T viewed(T value, FType type) {
        if (value.type() == type) {
            return value;
        }
        return value.type() == null || value == WANTED || !reached(value.type()).contains(type)
                ? null
                : lineage(value).filter(t -> t.type() == type).findFirst().orElseThrow();
    }

    private final Map<FType, Set<FType>> reached = new IdentityHashMap<>();

    /** The type and every known supertype, nearest first. */
    Set<FType> reached(FType type) {
        Set<FType> known = reached.get(type);
        if (known == null) {
            known =
                    lineage(self(type, Substitution.NONE))
                            .map(T::type)
                            .collect(Collectors.toCollection(LinkedHashSet::new));
            reached.put(type, known);
        }
        return known;
    }

    /** The value's type and every known supertype, nearest first, each with its type arguments. */
    Stream<T> lineage(T value) {
        if (value.type() == null || value == WANTED) {
            return Stream.empty();
        }
        Set<FType> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<T> open = new ArrayDeque<>(List.of(value));
        return Stream.generate(() -> next(open, seen)).takeWhile(Objects::nonNull);
    }

    private @Nullable T next(Deque<T> open, Set<FType> seen) {
        while (!open.isEmpty()) {
            T t = open.poll();
            if (seen.add(t.type())) {
                open.addAll(supertypes(t));
                open.addAll(librarySupertypes(t));
                return t;
            }
        }
        return null;
    }

    private List<T> librarySupertypes(T t) {
        FType type = t.type();
        List<T> out = new ArrayList<>();
        for (int i = 0; i < type.supers.size(); i++) {
            String path = type.superPaths.get(i);
            if (path != null && (type.file.library || scope.superType(type, i).isEmpty())) {
                FType up = scope.library(path, type.file);
                if (up != null) {
                    out.add(new T(up.simple, null, List.of(), up).with(toSupertype(t, i)));
                }
            }
        }
        return out;
    }

    /** The source supertypes, with the type arguments the value's own give them. */
    List<T> supertypes(T t) {
        FType type = t.decl();
        if (type == null) {
            return List.of();
        }
        List<T> out = new ArrayList<>();
        for (int i = 0; i < type.supers.size(); i++) {
            List<T> args = toSupertype(t, i);
            scope.superType(type, i).forEach(s -> out.add(new T(s.simple, s, args)));
        }
        return out;
    }

    /** The type arguments the value's type gives the supertype it writes at that place. */
    List<T> toSupertype(T t, int at) {
        FType type = t.type();
        Substitution known = bound(t);
        List<T> args = new ArrayList<>();
        for (String arg : type.superArgs.get(at)) {
            args.add(written.argument(arg, null, type.file, type, known));
        }
        return args;
    }

    /** Stands in a type for the variable that is looked for. */
    private static final T WANTED = new T("<wanted>", null, List.of(), new FType());

    /** What a type written with the variable, read through {@link #wanted}, says it is. */
    static Substitution wanted(String variable) {
        return name -> name.equals(variable) ? WANTED : null;
    }

    /** The type itself, its variables read through what is known of them. */
    T self(FType type, Substitution known) {
        List<T> args = new ArrayList<>();
        variables(type).forEach(v -> args.add(known.of(v)));
        boolean library = type.file.library;
        return new T(type.simple, library ? null : type, List.of(), library ? type : null)
                .with(args);
    }

    static boolean asks(@Nullable T pattern) {
        return pattern == WANTED
                || (pattern != null && pattern.args().stream().anyMatch(TypeArguments::asks));
    }

    /** The value as an unknown library type, known by name: its own, or one it is declared as. */
    private @Nullable T named(T value, String simple) {
        if (value.type() == null) {
            return value.simple().equals(simple) ? value : null;
        }
        List<T> as =
                lineage(value)
                        .flatMap(t ->
                                IntStream.range(0, t.type().supers.size())
                                        .filter(i -> simple.equals(t.type().supers.get(i)))
                                        .mapToObj(i -> new T(simple, null, toSupertype(t, i))))
                        .limit(1)
                        .toList();
        return as.isEmpty() ? null : as.get(0);
    }

    /** The part of the value that stands where the pattern has the wanted variable, or null. */
    @Nullable T read(@Nullable T pattern, @Nullable T value) {
        if (value == null || !asks(pattern)) {
            return null;
        }
        if (pattern == WANTED) {
            return value;
        }
        T as =
                pattern.type() != null
                        ? viewed(value, pattern.type())
                        : named(value, pattern.simple());
        if (as == null || as.args().size() != pattern.args().size()) {
            return null;
        }
        for (int i = 0; i < as.args().size(); i++) {
            T found = read(pattern.args().get(i), as.args().get(i));
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** A type written without its type arguments, with those the type it is wanted as tells. */
    T filled(T bare, @Nullable T as) {
        if (!lacksArguments(bare) || as == null || as.type() == null) {
            return bare;
        }
        List<String> names = variables(bare.type());
        List<T> args = new ArrayList<>();
        for (String variable : names) {
            List<T> asked = new ArrayList<>();
            for (String other : names) {
                asked.add(other.equals(variable) ? WANTED : null);
            }
            args.add(read(viewed(bare.with(asked), as.type()), as));
        }
        return args.stream().allMatch(Objects::isNull) ? bare : bare.with(args);
    }

    static boolean lacksArguments(T t) {
        return t.type() != null && t.args().isEmpty() && !variables(t.type()).isEmpty();
    }

    /** What the type variables of the value's own type stand for. */
    static Substitution bound(T t) {
        FType type = t.type();
        if (type == null) {
            return Substitution.NONE;
        }
        List<String> outer = outerVariables(type);
        List<String> own = new ArrayList<>(type.typeParams.keySet());
        List<String> all = new ArrayList<>(outer);
        all.addAll(own);
        List<T> args = t.args();
        if (args.size() == all.size()) {
            return name -> item(args, all, name);
        }
        if (!own.isEmpty() && args.size() == own.size()) {
            return name -> item(args, own, name);
        }
        return !outer.isEmpty() && args.size() == outer.size()
                ? name -> item(args, outer, name)
                : Substitution.NONE;
    }

    private static @Nullable T item(List<T> args, List<String> names, String name) {
        int at = names.indexOf(name);
        return at < 0 ? null : args.get(at);
    }

    /**
     * Whether a value of that type can be an instance of {@code candidate}, both seen as {@code
     * owner}: false only when type arguments of both are known and cannot be the same.
     */
    boolean mayBe(T value, FType owner, FType candidate) {
        T asOwner = viewed(value, owner);
        if (asOwner == null || asOwner.args().isEmpty()) {
            return true;
        }
        T asCandidate = viewed(self(candidate, Substitution.NONE), owner);
        if (asCandidate == null || asCandidate.args().size() != asOwner.args().size()) {
            return true;
        }
        for (int i = 0; i < asOwner.args().size(); i++) {
            if (certainlyDifferent(asOwner.args().get(i), asCandidate.args().get(i))) {
                return false;
            }
        }
        return true;
    }

    /** True only when both types are known and cannot be the same. */
    private boolean certainlyDifferent(T a, T b) {
        if (a == null || b == null) {
            return false;
        }
        if (a.open() || b.open()) {
            return !mayMeet(a, b);
        }
        if (headDifferent(a, b)) {
            return true;
        }
        if (a.args().size() != b.args().size()) {
            return false;
        }
        for (int i = 0; i < a.args().size(); i++) {
            if (certainlyDifferent(a.args().get(i), b.args().get(i))) {
                return true;
            }
        }
        return false;
    }

    /** Whether a type variable, known by its bound, can stand for the other type. */
    private boolean mayMeet(T a, T b) {
        if (a.type() == null || b.type() == null) {
            return true;
        }
        if (a.open() && b.open() && (a.type().isInterface || b.type().isInterface)) {
            return true;
        }
        return b.open() && mayExtend(a, b) || a.open() && mayExtend(b, a);
    }

    private boolean mayExtend(T sub, T sup) {
        return reached(sub.type()).contains(sup.type()) || scope.hasUnknownSuper(sub.decl());
    }

    private boolean headDifferent(T a, T b) {
        if (a.decl() != null && b.decl() != null) {
            return !a.decl().fqn.equals(b.decl().fqn);
        }
        if (a.decl() != null || b.decl() != null) {
            return a.decl() == null ? outsideOf(b, a) : outsideOf(a, b);
        }
        if (a.library() != null && b.library() != null) {
            return !a.library().fqn.equals(b.library().fqn);
        }
        if (a.simple() == null || b.simple() == null) {
            return false;
        }
        return !a.simple().equals(b.simple());
    }

    /**
     * Whether a type no source declares is certainly none the project type stands for: not a
     * supertype of it, which a wildcard may name.
     */
    private boolean outsideOf(T project, T other) {
        if (WrittenTypes.ARRAY.equals(other.simple())) {
            return true;
        }
        if (other.simple() == null
                || other.simple().equals(project.simple())
                || WrittenTypes.UNBOUNDED.equals(other.simple())) {
            return false;
        }
        return !scope.mayExtendOutside(project.decl(), other.simple())
                && !reached(project.decl()).contains(other.library());
    }
}
