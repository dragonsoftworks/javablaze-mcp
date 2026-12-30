package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.model.TExpr.Taken;
import com.dragonsoftworks.javablaze.rules.JdkLambdas;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** The type of a lambda parameter, from the type expected where the lambda is written. */
final class LambdaTypes {

    private final WrittenTypes written;
    private final TypeArguments arguments;
    private final CallVariables variables;
    private final LibraryResultTypes library;
    private final ExpressionTypes values;
    private final SiteResolver resolver;
    private final Set<Taken> open = new HashSet<>();

    LambdaTypes(
            WrittenTypes written,
            TypeArguments arguments,
            CallVariables variables,
            LibraryResultTypes library,
            ExpressionTypes values,
            SiteResolver resolver) {
        this.written = Objects.requireNonNull(written);
        this.arguments = Objects.requireNonNull(arguments);
        this.variables = Objects.requireNonNull(variables);
        this.library = Objects.requireNonNull(library);
        this.values = Objects.requireNonNull(values);
        this.resolver = Objects.requireNonNull(resolver);
    }

    /** What parameter {@code param} of a lambda gets where the type {@code wanted} is expected. */
    List<T> handed(TExpr wanted, int param, Ctx ctx) {
        if (wanted instanceof Taken at) {
            Set<T> elements = elements(at, param);
            if (!elements.isEmpty()) {
                return only(elements);
            }
            T element = library.handedByFactory(at);
            if (element != null) {
                return List.of(element);
            }
        }
        List<T> function = values.typeOf(wanted, ctx);
        T given = function.size() == 1 ? parameterOf(function.get(0), param) : null;
        return given == null ? List.of() : List.of(given);
    }

    /** The type arguments of the receiver that a library method hands a lambda passed to it. */
    private Set<T> elements(Taken at, int param) {
        Site call = at.call();
        Set<T> hit = new LinkedHashSet<>();
        for (T r : values.typeOf(call.recv, call.ctx)) {
            int[] idx =
                    r.decl() == null
                            ? JdkLambdas.argIndexes(r.simple(), call.name, at.arg())
                            : new int[0];
            if (param < idx.length && idx[param] < r.args().size()) {
                hit.add(r.args().get(idx[param]));
            }
        }
        return hit;
    }

    /** The one type the methods a call can reach declare for the argument there. */
    List<T> taken(Taken at) {
        // arguments that wait for each other's type tell nothing
        if (!open.add(at)) {
            return List.of();
        }
        try {
            return declaredFor(at);
        } finally {
            open.remove(at);
        }
    }

    private List<T> declaredFor(Taken at) {
        Set<T> types = new LinkedHashSet<>();
        for (FMethod m : resolver.resolve(at.call()).candidates()) {
            if (at.arg() >= m.params.size()) {
                return List.of();
            }
            types.addAll(
                    written.declared(
                            m.params.get(at.arg()),
                            m.argsOf(at.arg()),
                            m.ctx,
                            variables.beside(m, at)));
        }
        return only(types);
    }

    private static List<T> only(Set<T> types) {
        return types.size() == 1 && !types.contains(null) ? new ArrayList<>(types) : List.of();
    }

    /**
     * What a functional interface hands a parameter of its lambda: a type argument of a JDK
     * interface, or the parameter of a source interface's one method. Null when neither says.
     */
    private T parameterOf(T function, int param) {
        if (function.decl() == null) {
            int[] idx = JdkLambdas.functionalIndexes(function.simple());
            return param < idx.length ? WrittenTypes.typeArg(function, idx[param]) : null;
        }
        FMethod only = function.decl().functionalMethod().orElse(null);
        if (only == null || param >= only.params.size()) {
            return null;
        }
        List<T> types =
                written.declared(
                        only.params.get(param),
                        only.argsOf(param),
                        only.ctx,
                        arguments.of(function, only.owner));
        return types.size() == 1 && !WrittenTypes.allTypeVariables(types, only.owner.file)
                ? types.get(0)
                : null;
    }
}
