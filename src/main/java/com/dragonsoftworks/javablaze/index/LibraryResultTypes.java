package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.model.TExpr.CallOf;
import com.dragonsoftworks.javablaze.model.TExpr.Function;
import com.dragonsoftworks.javablaze.model.TExpr.Implicit;
import com.dragonsoftworks.javablaze.model.TExpr.LambdaParam;
import com.dragonsoftworks.javablaze.model.TExpr.Name;
import com.dragonsoftworks.javablaze.model.TExpr.Taken;
import com.dragonsoftworks.javablaze.rules.JdkLambdas;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** What a call into the JDK or Mockito gives back, read from its arguments. */
final class LibraryResultTypes {

    private final TypeScope scope;
    private final ExpressionTypes values;

    LibraryResultTypes(TypeScope scope, ExpressionTypes values) {
        this.scope = Objects.requireNonNull(scope);
        this.values = Objects.requireNonNull(values);
    }

    private static final Set<String> STUBBERS =
            Set.of("doReturn", "doThrow", "doNothing", "doAnswer", "doCallRealMethod");

    private static final String CAPTOR = "ArgumentCaptor";

    /**
     * A library call that gives back what it was given: Mockito's {@code verify(x)}, {@code
     * doX().when(x)} and {@code spy(x)}, and {@code mock(C.class)} or {@code getBean(C.class)}. A
     * captor made for a class holds it.
     */
    List<T> handedBack(Site site) {
        if (site.args.isEmpty() || !echoes(site)) {
            return List.of();
        }
        List<T> arg = values.typeOf(site.args.get(0), site.ctx);
        if (arg.size() == 1 && arg.get(0).decl() == null && "Class".equals(arg.get(0).simple())) {
            return madeFor(site, arg.get(0));
        }
        boolean instance = "verify".equals(site.name) || "when".equals(site.name);
        return instance || "spy".equals(site.name) ? arg : List.of();
    }

    private boolean echoes(Site site) {
        return switch (site.name) {
            case "verify" -> mockito(site) || receiverIs(site, "InOrder");
            case "when" -> stubbed(site.recv);
            case "spy", "mock", "getBean" -> true;
            case "forClass" -> site.recv instanceof Name n && CAPTOR.equals(n.id());
            default -> false;
        };
    }

    /** What a call gives back for the {@code Class} value it was handed. */
    private static List<T> madeFor(Site site, T type) {
        if ("forClass".equals(site.name)) {
            return List.of(new T(CAPTOR, null, type.args()));
        }
        T named = type.args().isEmpty() ? null : type.args().get(0);
        return named == null ? List.of() : List.of(named);
    }

    private static boolean mockito(Site s) {
        if (s.recv instanceof Name n) {
            return "Mockito".equals(n.id()) || "BDDMockito".equals(n.id());
        }
        String owner = s.ctx.file.staticMembers.get(s.name);
        return s.recv instanceof Implicit
                && (owner != null
                        ? owner.endsWith("Mockito")
                        : s.ctx.file.staticOwners.contains("Mockito"));
    }

    private boolean receiverIs(Site s, String simple) {
        return values.typeOf(s.recv, s.ctx).stream().anyMatch(t -> simple.equals(t.simple()));
    }

    private static boolean stubbed(TExpr recv) {
        return recv instanceof CallOf c
                && (STUBBERS.contains(c.site().name) || stubbed(c.site().recv));
    }

    /** The result type of a JDK generic method, from its receiver's or call's type arguments. */
    List<T> jdkResultType(Site site) {
        T made = made(site);
        if (made != null) {
            return List.of(made);
        }
        List<T> recv = values.typeOf(site.recv, site.ctx);
        if (recv.size() != 1 || recv.get(0).decl() != null) {
            return List.of();
        }
        T r = recv.get(0);
        boolean typed = !r.args().isEmpty();
        List<T> mapped = typed ? lambdaResult(r, site) : List.of();
        if (!mapped.isEmpty()) {
            return mapped;
        }
        JdkLambdas.Result ret =
                typed
                        ? JdkLambdas.result(r.simple(), site.name)
                        : JdkLambdas.staticResult(r.simple(), site.name);
        return ret == null ? List.of() : assembled(ret, r, typed, site);
    }

    private List<T> assembled(JdkLambdas.Result ret, T r, boolean typed, Site site) {
        List<T> parts = new ArrayList<>();
        for (int i : ret.from()) {
            T part = typed ? WrittenTypes.typeArg(r, i) : valueType(site, i);
            if (part == null) {
                // the factory's own type is known, whatever it holds
                return ret.wrap() == null ? List.of() : List.of(new T(ret.wrap(), null));
            }
            parts.add(part);
        }
        if (ret.wrap() == null) {
            return parts.size() == 1 ? List.of(parts.get(0)) : List.of();
        }
        return List.of(new T(ret.wrap(), null, parts));
    }

    /** A stream, optional or publisher of what a lambda gives back, and the entries of a map. */
    private List<T> lambdaResult(T r, Site site) {
        if ("entrySet".equals(site.name) && JdkLambdas.result(r.simple(), "values") != null) {
            return List.of(new T("Set", null, List.of(new T("Entry", null, r.args()))));
        }
        if ("collect".equals(site.name) && "Stream".equals(r.simple()) && site.argc == 1) {
            T collected = givenBack(site.args.get(0), site.ctx);
            return collected == null ? List.of() : List.of(collected);
        }
        Optional<String> into = JdkLambdas.mappedInto(r.simple(), site.name);
        if (into.isEmpty() || site.args.isEmpty() || !(site.args.get(0) instanceof Function f)) {
            return List.of();
        }
        String wrap = into.orElseThrow();
        List<T> back = values.typeOf(f.result(), site.ctx);
        if (back.size() != 1) {
            return List.of(new T(wrap, null));
        }
        T given = back.get(0);
        if (!JdkLambdas.flattens(site.name)) {
            return List.of(new T(wrap, null, List.of(given)));
        }
        // a Flux of the elements of a Mono, a list or another publisher its lambda returned
        return List.of(wrap.equals(given.simple()) ? given : new T(wrap, null, given.args()));
    }

    /** What a static factory of the JDK makes for the place it is written in; null when no one. */
    private T made(Site site) {
        String owner = staticOwner(site);
        return JdkLambdas.made(owner, site.name, site.argc)
                .map(type -> WrittenTypes.library(type, name -> part(name, site)))
                .orElse(null);
    }

    /** E is the element a factory's result is made for; A, B and C what its arguments give back. */
    private T part(String name, Site site) {
        return switch (name) {
            case "E" -> element(site);
            case "A", "B", "C" -> givenBack(site.args.get(name.charAt(0) - 'A'), site.ctx);
            default -> null;
        };
    }

    private T element(Site site) {
        return site.wanted == null ? null : only(new LambdaParam(site.wanted, 0), site.ctx);
    }

    /** What a lambda, a functional value or a collector gives back. */
    private T givenBack(TExpr e, Ctx ctx) {
        if (e instanceof Function f) {
            return only(f.result(), ctx);
        }
        T value = only(e, ctx);
        if (value == null || value.decl() != null) {
            return null;
        }
        return WrittenTypes.typeArg(value, JdkLambdas.givenBack(value.simple()));
    }

    private T only(TExpr e, Ctx ctx) {
        List<T> types = values.typeOf(e, ctx);
        return types.size() == 1 ? types.get(0) : null;
    }

    /**
     * What a static factory hands the lambda, comparator or collector passed there: the element its
     * own result is made for, or what the argument before gives back. Null when it is no such
     * factory.
     */
    T handedByFactory(Taken at) {
        Site site = at.call();
        String owner = staticOwner(site);
        if (JdkLambdas.takesElements(owner, site.name, at.arg())) {
            return element(site);
        }
        return at.arg() == 1 && JdkLambdas.passesOn(owner, site.name)
                ? givenBack(site.args.get(0), site.ctx)
                : null;
    }

    /** The library type a static call names, written or imported; empty when none. */
    private String staticOwner(Site site) {
        if (site.recv instanceof Name) {
            T named = only(site.recv, site.ctx);
            return named == null || named.decl() != null ? "" : named.simple();
        }
        if (!(site.recv instanceof Implicit)
                || !scope.staticOwnersOf(site.name, site.ctx).isEmpty()) {
            return "";
        }
        String single = site.ctx.file.staticMembers.get(site.name);
        if (single != null) {
            return single;
        }
        return site.ctx.file.staticOwners.contains("Collectors") ? "Collectors" : "";
    }

    private T valueType(Site site, int i) {
        return i < site.args.size() ? only(site.args.get(i), site.ctx) : null;
    }
}
