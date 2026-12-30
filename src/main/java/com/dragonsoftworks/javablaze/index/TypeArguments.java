package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.FType;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;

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
        if (owner.typeParams.isEmpty() || value.decl() == null) {
            return Substitution.NONE;
        }
        Deque<T> open = new ArrayDeque<>(List.of(value));
        Set<FType> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        while (!open.isEmpty()) {
            T t = open.poll();
            if (t.decl() == owner) {
                return bound(t);
            }
            if (seen.add(t.decl())) {
                open.addAll(supertypes(t));
            }
        }
        return Substitution.NONE;
    }

    /** The source supertypes, with the type arguments the value's own give them. */
    List<T> supertypes(T t) {
        FType type = t.decl();
        List<T> out = new ArrayList<>();
        for (int i = 0; i < type.supers.size(); i++) {
            List<T> args = toSupertype(t, i);
            scope.superType(type, i).forEach(s -> out.add(new T(s.simple, s, args)));
        }
        return out;
    }

    /** The type arguments the value's type gives the supertype it writes at that place. */
    List<T> toSupertype(T t, int at) {
        FType type = t.decl();
        Substitution known = bound(t);
        List<T> args = new ArrayList<>();
        for (String arg : type.superArgs.get(at)) {
            args.add(written.argument(arg, null, type.file, type, known));
        }
        return args;
    }

    private static Substitution bound(T t) {
        List<String> variables = new ArrayList<>(t.decl().typeParams.keySet());
        return variables.size() == t.args().size()
                ? name -> WrittenTypes.typeArg(t, variables.indexOf(name))
                : Substitution.NONE;
    }
}
