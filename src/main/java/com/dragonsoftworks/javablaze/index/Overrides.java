package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;

import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Which method overrides which: the parameters are compared as the subclass sees them, with the
 * type arguments it gives its supertype filled in.
 */
final class Overrides {

    private final TypeScope scope;
    private final WrittenTypes written;
    private final TypeArguments arguments;
    private final Map<FMethod, Map<FMethod, Boolean>> known = new IdentityHashMap<>();

    Overrides(TypeScope scope, WrittenTypes written, TypeArguments arguments) {
        this.scope = Objects.requireNonNull(scope);
        this.written = Objects.requireNonNull(written);
        this.arguments = Objects.requireNonNull(arguments);
    }

    /** Whether the method overrides or implements {@code up}, a method of a supertype. */
    boolean overrides(FMethod m, FMethod up) {
        // by names a type variable matches any type: what fails there overrides nothing
        if (m.owner == up.owner || !m.overrides(up)) {
            return false;
        }
        return known.computeIfAbsent(m, k -> new HashMap<>())
                .computeIfAbsent(up, u -> scope.isSubtype(m.owner, u.owner) && sameParams(m, u));
    }

    private boolean sameParams(FMethod m, FMethod up) {
        List<String> own = List.copyOf(m.typeParams.keySet());
        List<String> theirs = List.copyOf(up.typeParams.keySet());
        if (!own.isEmpty() && own.size() != theirs.size()) {
            return false;
        }
        List<String> around = TypeArguments.variables(m.owner);
        Substitution mine = name -> variable(name, own, around);
        T as = arguments.viewed(arguments.self(m.owner, mine), up.owner);
        if (as == null) {
            return true;
        }
        Substitution given = TypeArguments.bound(as);
        Substitution seen =
                name -> theirs.contains(name) ? variable(name, theirs, List.of()) : given.of(name);
        boolean raw = TypeArguments.lacksArguments(as);
        for (int i = 0; i < m.params.size(); i++) {
            T param = param(m, i, mine);
            String name = up.params.get(i).replace("...", "").replace("[]", "");
            boolean ofMethod = theirs.contains(name);
            boolean ofType = !ofMethod && up.declaresTypeVar(name);
            if (ofType && !raw && given.of(name) == null) {
                // nothing tells what the variable stands for
                continue;
            }
            boolean asSeen = !(ofType && raw) && same(param, param(up, i, seen));
            boolean asErased = own.isEmpty() && (ofMethod || raw) && same(param, erased(up, i));
            if (!asSeen && !asErased) {
                return false;
            }
        }
        return true;
    }

    /** Stands for a type variable: one of a method by its place, one of a type by its name. */
    private static @Nullable T variable(String name, List<String> own, List<String> around) {
        int at = own.indexOf(name);
        if (at >= 0) {
            return new T("<" + at + ">", null);
        }
        return around.contains(name) ? new T("<" + name + ">", null) : null;
    }

    /** The one type of a parameter, varargs as an array; null when it names none or several. */
    private @Nullable T param(FMethod m, int at, Substitution known) {
        String path = m.pathOf(at);
        boolean spread = m.varargs && at == m.params.size() - 1;
        List<T> types = written.declared(path.replace("...", ""), List.of(), m.ctx, known);
        T type = types.size() == 1 ? types.get(0) : null;
        return type != null && spread ? WrittenTypes.arrayOf(types) : type;
    }

    /** The parameter with its type variable read as the first type that bounds it. */
    private @Nullable T erased(FMethod m, int at) {
        T type = param(m, at, Substitution.NONE);
        return type == null ? null : unbounded(type, m);
    }

    private T unbounded(T type, FMethod m) {
        if (WrittenTypes.ARRAY.equals(type.simple())) {
            T held = WrittenTypes.typeArg(type, 0);
            return held == null ? type : WrittenTypes.arrayOf(List.of(unbounded(held, m)));
        }
        return WrittenTypes.UNBOUNDED.equals(type.simple())
                ? written.resolveName("Object", m.ctx).get(0)
                : type;
    }

    /** Whether two types are the same, their type arguments aside; true when one is not known. */
    private static boolean same(@Nullable T a, @Nullable T b) {
        if (a == null || b == null) {
            return true;
        }
        boolean array = WrittenTypes.ARRAY.equals(a.simple());
        if (array != WrittenTypes.ARRAY.equals(b.simple())) {
            return false;
        }
        if (array) {
            return same(WrittenTypes.typeArg(a, 0), WrittenTypes.typeArg(b, 0));
        }
        FType one = a.type();
        FType other = b.type();
        return one == null || other == null
                ? Objects.equals(a.simple(), b.simple())
                : Objects.equals(one.fqn, other.fqn);
    }
}
