package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.model.TExpr.Function;
import com.dragonsoftworks.javablaze.rules.JdkLambdas;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** What a call gives back: from the methods it can reach, else from library knowledge. */
final class CallResultTypes {

    private final TypeScope scope;
    private final WrittenTypes written;
    private final ExpressionTypes values;
    private final SiteResolver resolver;
    private final LibraryResultTypes library;

    CallResultTypes(
            TypeScope scope, WrittenTypes written, ExpressionTypes values, SiteResolver resolver) {
        this.scope = Objects.requireNonNull(scope);
        this.written = Objects.requireNonNull(written);
        this.values = Objects.requireNonNull(values);
        this.resolver = Objects.requireNonNull(resolver);
        this.library = new LibraryResultTypes(values);
    }

    List<T> callResultType(Site site) {
        Map<String, T> out = new LinkedHashMap<>();
        for (FMethod m : resolver.resolve(site).candidates()) {
            if (m.ret == null) {
                continue;
            }
            for (T t : returned(m, site)) {
                out.putIfAbsent(t.simple() + "@" + (t.decl() == null ? "" : t.decl().fqn), t);
            }
        }
        if (out.size() == 1) {
            return new ArrayList<>(out.values());
        }
        if (!out.isEmpty()) {
            return List.of();
        }
        List<T> handed = library.handedBack(site);
        return handed.isEmpty() ? library.jdkResultType(site) : handed;
    }

    /** What a method gives back there, its own type variables read from the call's arguments. */
    private List<T> returned(FMethod m, Site site) {
        T bound = m.typeParams.containsKey(m.ret) ? variable(m, m.ret, site) : null;
        if (bound != null) {
            return List.of(bound);
        }
        List<T> types = written.resolveName(m.ret, m.ctx);
        if (m.retArgs.stream().noneMatch(a -> a != null && m.typeParams.containsKey(a))) {
            return written.withArgs(types, m.retArgs, m.ctx.file, m.ctx.type);
        }
        List<T> args = new ArrayList<>();
        for (String a : m.retArgs) {
            args.add(
                    a != null && m.typeParams.containsKey(a)
                            ? variable(m, a, site)
                            : written.argument(a, m, m.ctx.file, m.ctx.type));
        }
        return types.stream().map(t -> new T(t.simple(), t.decl(), args)).toList();
    }

    /**
     * What a method's type variable stands for in one call: the type of the argument declared as
     * it, the type argument at its place, or what a lambda passed there gives back. Null when no
     * argument tells.
     */
    private T variable(FMethod m, String name, Site site) {
        for (int i = 0; i < Math.min(m.params.size(), site.args.size()); i++) {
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
        List<String> args = m.paramArgs.get(i);
        int at = args.indexOf(name);
        TExpr arg = site.args.get(i);
        if (name.equals(declared)) {
            return values.typeOf(arg, site.ctx);
        }
        if (at < 0) {
            return List.of();
        }
        if (arg instanceof Function f) {
            return givesBack(declared, at, m) ? values.typeOf(f.result(), site.ctx) : List.of();
        }
        List<T> held = values.typeOf(arg, site.ctx);
        T part =
                held.size() == 1 && held.get(0).args().size() == args.size()
                        ? WrittenTypes.typeArg(held.get(0), at)
                        : null;
        return part == null ? List.of() : List.of(part);
    }

    /** Whether the one method of a functional interface gives back its type argument {@code at}. */
    private boolean givesBack(String declared, int at, FMethod m) {
        List<FType> own = scope.typeInScope(declared, m.ctx.file, m.owner);
        if (own.isEmpty()) {
            return JdkLambdas.givenBack(declared) == at;
        }
        if (own.size() != 1 || !own.get(0).isInterface) {
            return false;
        }
        List<FMethod> abstracts = own.get(0).methods.stream().filter(x -> !x.isStatic).toList();
        return abstracts.size() == 1
                && new ArrayList<>(own.get(0).typeParams.keySet()).indexOf(abstracts.get(0).ret)
                        == at;
    }
}
