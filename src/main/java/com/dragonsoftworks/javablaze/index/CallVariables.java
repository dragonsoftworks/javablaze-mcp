package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.model.TExpr.Function;
import com.dragonsoftworks.javablaze.model.TExpr.Implicit;
import com.dragonsoftworks.javablaze.rules.JdkLambdas;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** What the type variables of a called method and of its class stand for in one call. */
final class CallVariables {

    private final TypeScope scope;
    private final TypeArguments arguments;
    private final ExpressionTypes values;

    CallVariables(TypeScope scope, TypeArguments arguments, ExpressionTypes values) {
        this.scope = Objects.requireNonNull(scope);
        this.arguments = Objects.requireNonNull(arguments);
        this.values = Objects.requireNonNull(values);
    }

    /** The variables read from the receiver and from every argument. */
    Substitution in(FMethod m, Site site) {
        return known(m, site, true);
    }

    /** As {@link #in}, without what a lambda gives back: its parameters are typed first. */
    Substitution beforeLambdas(FMethod m, Site site) {
        return known(m, site, false);
    }

    private Substitution known(FMethod m, Site site, boolean lambdas) {
        return name -> {
            if (m.typeParams.containsKey(name)) {
                return variable(m, name, site, lambdas);
            }
            return m.owner.typeParams.containsKey(name) ? receiver(m.owner, site).of(name) : null;
        };
    }

    /** What the variables of the class stand for in the one receiver that has the member. */
    private Substitution receiver(FType owner, Site site) {
        if (site.recv instanceof Implicit) {
            for (FType t = site.ctx.type; t != null; t = t.outer) {
                if (scope.isSubtype(t, owner)) {
                    return arguments.of(new T(t.simple, t), owner);
                }
            }
            return Substitution.NONE;
        }
        List<T> held =
                values.typeOf(site.recv, site.ctx).stream()
                        .filter(t -> t.decl() != null && scope.isSubtype(t.decl(), owner))
                        .toList();
        return held.size() == 1 ? arguments.of(held.get(0), owner) : Substitution.NONE;
    }

    /**
     * What a method's type variable stands for in one call: the type of the argument declared as
     * it, the type argument at its place, or what a lambda passed there gives back. Null when no
     * argument tells.
     */
    private T variable(FMethod m, String name, Site site, boolean lambdas) {
        for (int i = 0; i < Math.min(m.params.size(), site.args.size()); i++) {
            if (!lambdas && site.args.get(i) instanceof Function) {
                continue;
            }
            List<T> types = told(m, name, i, site);
            if (types.size() == 1 && !WrittenTypes.allTypeVariables(types, site.ctx.file)) {
                return types.get(0);
            }
        }
        return null;
    }

    /** What the argument at {@code i} says the type variable is; empty when it says nothing. */
    private List<T> told(FMethod m, String name, int i, Site site) {
        String declared = m.params.get(i);
        List<String> args = m.argsOf(i);
        int at = args.indexOf(name);
        TExpr arg = site.args.get(i);
        if (name.equals(declared)) {
            return values.typeOf(arg, site.ctx);
        }
        if (at < 0) {
            return List.of();
        }
        List<FType> own = scope.typeInScope(declared, m.ctx.file, m.owner);
        if (arg instanceof Function f) {
            return givesBack(declared, own, at) ? values.typeOf(f.result(), site.ctx) : List.of();
        }
        List<T> held = values.typeOf(arg, site.ctx);
        T part = held.size() == 1 ? part(held.get(0), own, at, args.size()) : null;
        return part == null ? List.of() : List.of(part);
    }

    /** The type argument {@code at} of the parameter's type, read off the value passed there. */
    private T part(T held, List<FType> declared, int at, int size) {
        if (held.decl() != null && declared.size() == 1) {
            List<String> variables = new ArrayList<>(declared.get(0).typeParams.keySet());
            return at < variables.size()
                    ? arguments.of(held, declared.get(0)).of(variables.get(at))
                    : null;
        }
        return held.args().size() == size ? WrittenTypes.typeArg(held, at) : null;
    }

    /** Whether the one method of a functional interface gives back its type argument {@code at}. */
    private static boolean givesBack(String declared, List<FType> own, int at) {
        if (own.isEmpty()) {
            return JdkLambdas.givenBack(declared) == at;
        }
        if (own.size() != 1) {
            return false;
        }
        List<String> variables = new ArrayList<>(own.get(0).typeParams.keySet());
        return own.get(0)
                .functionalMethod()
                .filter(x -> variables.indexOf(x.ret) == at)
                .isPresent();
    }
}
