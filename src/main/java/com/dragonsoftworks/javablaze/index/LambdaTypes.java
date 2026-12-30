package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.model.TExpr.Taken;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** The type of a lambda parameter, from the type expected where the lambda is written. */
final class LambdaTypes {

    private final WrittenTypes written;
    private final Functional functional;
    private final CallVariables variables;
    private final LibraryMethods methods;
    private final ExpressionTypes values;
    private final SiteResolver resolver;
    private final Once<Taken, List<T>> taken;

    LambdaTypes(
            WrittenTypes written,
            Functional functional,
            CallVariables variables,
            LibraryMethods methods,
            ExpressionTypes values,
            SiteResolver resolver,
            Once.Depth depth) {
        this.written = Objects.requireNonNull(written);
        this.functional = Objects.requireNonNull(functional);
        this.variables = Objects.requireNonNull(variables);
        this.methods = Objects.requireNonNull(methods);
        this.taken = new Once<>(depth, List.of());
        this.values = Objects.requireNonNull(values);
        this.resolver = Objects.requireNonNull(resolver);
    }

    /** What parameter {@code param} of a lambda gets where the type {@code wanted} is expected. */
    List<T> handed(TExpr wanted, int param, Ctx ctx) {
        List<T> function = values.typeOf(wanted, ctx);
        T given = function.size() == 1 ? functional.parameter(function.get(0), param) : null;
        return given == null ? List.of() : List.of(given);
    }

    /** The one type the methods a call can reach declare for the argument there. */
    List<T> taken(Taken at) {
        // arguments that wait for each other's type tell nothing
        return taken.of(at, this::declaredFor);
    }

    private List<T> declaredFor(Taken at) {
        List<FMethod> reached = resolver.resolve(at.call()).candidates();
        Set<T> types = new LinkedHashSet<>();
        for (FMethod m : reached.isEmpty() ? methods.called(at.call()) : reached) {
            int param = m.paramOf(at.arg());
            if (param < 0) {
                return List.of();
            }
            types.addAll(
                    written.declared(
                            m.pathOf(param), m.argsOf(param), m.ctx, variables.beside(m, at)));
        }
        return only(types);
    }

    private static List<T> only(Set<T> types) {
        return types.size() == 1 && !types.contains(null) ? new ArrayList<>(types) : List.of();
    }
}
