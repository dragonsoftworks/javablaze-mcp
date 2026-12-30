package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.TExpr.Function;
import com.dragonsoftworks.javablaze.model.TExpr.Gives;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/** The one method an interface leaves to the lambda written for it, and its types. */
final class Functional {

    /** The public methods of every object: an interface that declares one leaves nothing open. */
    private static final Set<String> OF_OBJECT = Set.of("equals", "hashCode", "toString");

    private final TypeArguments arguments;
    private final WrittenTypes written;
    private final Map<FType, @Nullable FMethod> known = new IdentityHashMap<>();

    Functional(TypeArguments arguments, WrittenTypes written) {
        this.arguments = Objects.requireNonNull(arguments);
        this.written = Objects.requireNonNull(written);
    }

    /** The one abstract method; null for a class or an interface with another number of them. */
    @Nullable FMethod method(@Nullable FType type) {
        if (type == null || !type.isInterface) {
            return null;
        }
        if (!known.containsKey(type)) {
            known.put(type, open(type));
        }
        return known.get(type);
    }

    private @Nullable FMethod open(FType type) {
        List<FMethod> declared =
                arguments
                        .lineage(new T(type.simple, type))
                        .flatMap(t -> declaredBy(t.type()))
                        .filter(m -> !m.isStatic && !OF_OBJECT.contains(m.name))
                        .toList();
        List<FMethod> open = new ArrayList<>();
        for (int i = 0; i < declared.size(); i++) {
            FMethod m = declared.get(i);
            if (m.isAbstract && declared.subList(0, i).stream().noneMatch(n -> hides(n, m))) {
                open.add(m);
            }
        }
        return open.size() == 1 ? open.get(0) : null;
    }

    /** Whether the interface method has the parameters and the kind of result the lambda has. */
    static boolean takes(FMethod wanted, Function f) {
        if (f.params() != null && f.params().size() != wanted.params.size()) {
            return false;
        }
        return f.gives() != ("void".equals(wanted.ret) ? Gives.VALUE : Gives.NOTHING);
    }

    private static Stream<FMethod> declaredBy(FType type) {
        return type.file.library ? LibraryTypes.methods(type) : type.methods.stream();
    }

    private static boolean hides(FMethod nearer, FMethod m) {
        return nearer.name.equals(m.name) && nearer.params.size() == m.params.size();
    }

    /** What the interface hands parameter {@code param} of its lambda; null when unknown. */
    @Nullable T parameter(T function, int param) {
        FMethod m = method(function.type());
        return m == null || param >= m.params.size()
                ? null
                : only(m.pathOf(param), m.argsOf(param), m, function);
    }

    /** What the interface wants its lambda to give back; null when unknown. */
    @Nullable T result(T function) {
        FMethod m = method(function.type());
        return m == null || m.ret == null ? null : only(m.ret, m.retArgs, m, function);
    }

    private @Nullable T only(String name, List<String> args, FMethod m, T function) {
        List<T> types = written.declared(name, args, m.ctx, arguments.of(function, m.owner));
        return types.size() == 1 && !WrittenTypes.allTypeVariables(types, m.owner.file)
                ? types.get(0)
                : null;
    }
}
