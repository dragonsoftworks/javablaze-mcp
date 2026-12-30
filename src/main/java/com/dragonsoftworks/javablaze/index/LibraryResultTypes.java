package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.model.TExpr.CallOf;
import com.dragonsoftworks.javablaze.model.TExpr.Function;
import com.dragonsoftworks.javablaze.model.TExpr.Implicit;
import com.dragonsoftworks.javablaze.model.TExpr.Name;
import com.dragonsoftworks.javablaze.rules.JdkLambdas;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** What a call into the JDK or Mockito gives back, read from its arguments. */
final class LibraryResultTypes {

    private final ExpressionTypes values;

    LibraryResultTypes(ExpressionTypes values) {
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

    /** The result type of a generic method of Spring or Reactor, and a copy of an array. */
    List<T> byTable(Site site) {
        List<T> recv = values.typeOf(site.recv, site.ctx);
        if (recv.size() != 1 || recv.get(0).type() != null) {
            return List.of();
        }
        T r = recv.get(0);
        if (WrittenTypes.ARRAY.equals(r.simple())) {
            return "clone".equals(site.name) ? recv : List.of();
        }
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
                return ret.wrap() == null ? List.of() : List.of(made(ret.wrap(), List.of()));
            }
            parts.add(part);
        }
        if (ret.wrap() == null) {
            return parts.size() == 1 ? List.of(parts.get(0)) : List.of();
        }
        return List.of(made(ret.wrap(), parts));
    }

    /** A publisher of what a lambda gives back. */
    private List<T> lambdaResult(T r, Site site) {
        Optional<String> into = JdkLambdas.mappedInto(r.simple(), site.name);
        if (into.isEmpty() || site.args.isEmpty() || !(site.args.get(0) instanceof Function f)) {
            return List.of();
        }
        String wrap = into.orElseThrow();
        List<T> back = values.typeOf(f.result(), site.ctx);
        if (back.size() != 1) {
            return List.of(made(wrap, List.of()));
        }
        T given = back.get(0);
        if (!JdkLambdas.flattens(site.name)) {
            return List.of(made(wrap, List.of(given)));
        }
        // a Flux of the elements of a Mono, a list or another publisher its lambda returned
        return List.of(wrap.equals(given.simple()) ? given : made(wrap, given.args()));
    }

    /** The type a table names, one of the JDK with its signatures. */
    private static T made(String name, List<T> args) {
        FType library =
                switch (name) {
                    case "List", "Optional" -> LibraryTypes.named("java.util." + name);
                    case "Stream" -> LibraryTypes.named("java.util.stream.Stream");
                    default -> null;
                };
        return new T(name, null, List.of(), library).with(args);
    }

    private T only(TExpr e, Ctx ctx) {
        List<T> types = values.typeOf(e, ctx);
        return types.size() == 1 ? types.get(0) : null;
    }

    private T valueType(Site site, int i) {
        return i < site.args.size() ? only(site.args.get(i), site.ctx) : null;
    }
}
