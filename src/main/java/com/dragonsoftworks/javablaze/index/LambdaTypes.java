package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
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

    private final TypeScope scope;
    private final WrittenTypes written;
    private final ExpressionTypes values;
    private final SiteResolver resolver;

    LambdaTypes(
            TypeScope scope, WrittenTypes written, ExpressionTypes values, SiteResolver resolver) {
        this.scope = Objects.requireNonNull(scope);
        this.written = Objects.requireNonNull(written);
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

    /**
     * The type the method's functional parameter at the lambda's place hands the lambda's
     * parameter: a type argument of a JDK interface, or the parameter of a source interface's one
     * method. Null when neither says.
     */
    private T takenType(FMethod m, LambdaParam p) {
        if (p.arg() >= m.params.size() || m.params.get(p.arg()) == null) {
            return null;
        }
        String declared = m.params.get(p.arg());
        List<FType> own = scope.typeInScope(declared, m.ctx.file, m.owner);
        if (own.isEmpty()) {
            int[] idx = JdkLambdas.functionalIndexes(declared);
            List<String> args = m.paramArgs.get(p.arg());
            if (p.param() >= idx.length || idx[p.param()] >= args.size()) {
                return null;
            }
            return written.argument(args.get(idx[p.param()]), m, m.ctx.file, m.owner);
        }
        if (own.size() != 1 || !own.get(0).isInterface) {
            return null;
        }
        FType iface = own.get(0);
        List<FMethod> abstracts = iface.methods.stream().filter(x -> !x.isStatic).toList();
        if (abstracts.size() != 1 || p.param() >= abstracts.get(0).params.size()) {
            return null;
        }
        return written.onlyType(
                abstracts.get(0).params.get(p.param()), abstracts.get(0), iface.file, iface);
    }
}
