package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr.LambdaParam;
import com.dragonsoftworks.javablaze.rules.JdkLambdas;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** The type of a lambda parameter, from where the lambda is passed. */
final class LambdaTypes {

    private final WrittenTypes written;
    private final TypeArguments arguments;
    private final CallVariables variables;
    private final ExpressionTypes values;
    private final SiteResolver resolver;

    LambdaTypes(
            WrittenTypes written,
            TypeArguments arguments,
            CallVariables variables,
            ExpressionTypes values,
            SiteResolver resolver) {
        this.written = Objects.requireNonNull(written);
        this.arguments = Objects.requireNonNull(arguments);
        this.variables = Objects.requireNonNull(variables);
        this.values = Objects.requireNonNull(values);
        this.resolver = Objects.requireNonNull(resolver);
    }

    /**
     * A lambda parameter's type: from the declared type arguments of the receiver the lambda is
     * passed to (JDK table), else from the functional interface a project method takes there.
     */
    List<T> lambdaParamType(LambdaParam p) {
        Site call = p.call();
        Set<T> hit = new LinkedHashSet<>();
        for (T r : values.typeOf(call.recv, call.ctx)) {
            int[] idx =
                    r.decl() == null
                            ? JdkLambdas.argIndexes(r.simple(), call.name, p.arg())
                            : new int[0];
            if (p.param() < idx.length && idx[p.param()] < r.args().size()) {
                hit.add(r.args().get(idx[p.param()]));
            }
        }
        if (hit.isEmpty()) {
            Set<T> taken = new LinkedHashSet<>();
            for (FMethod m : resolver.resolve(call).candidates()) {
                taken.add(takenType(m, p));
            }
            return taken.size() == 1 && !taken.contains(null) ? new ArrayList<>(taken) : List.of();
        }
        if (hit.size() != 1 || hit.contains(null)) {
            return List.of();
        }
        return new ArrayList<>(hit);
    }

    /** The type the method's functional parameter at the lambda's place hands its parameter. */
    private T takenType(FMethod m, LambdaParam p) {
        if (p.arg() >= m.params.size()) {
            return null;
        }
        List<T> taken =
                written.declared(
                        m.params.get(p.arg()),
                        m.argsOf(p.arg()),
                        m.ctx,
                        variables.beforeLambdas(m, p.call()));
        return taken.size() == 1 ? parameterOf(taken.get(0), p.param()) : null;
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
