package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.model.TExpr.Applied;
import com.dragonsoftworks.javablaze.model.TExpr.CallOf;
import com.dragonsoftworks.javablaze.model.TExpr.Implicit;
import com.dragonsoftworks.javablaze.model.TExpr.Name;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/** What a call into Mockito or the bean factory gives back, read from what it is handed. */
final class LibraryResultTypes {

    private final ExpressionTypes values;

    LibraryResultTypes(ExpressionTypes values) {
        this.values = Objects.requireNonNull(values);
    }

    private static final Set<String> STUBBERS =
            Set.of("doReturn", "doThrow", "doNothing", "doAnswer", "doCallRealMethod");

    /**
     * A library call that gives back what it was given: Mockito's {@code verify(x)}, {@code
     * doX().when(x)} and {@code spy(x)}, and {@code mock(C.class)} or {@code getBean(C.class)}.
     */
    List<T> handedBack(Site site) {
        if (site.args.isEmpty() || !echoes(site)) {
            return List.of();
        }
        List<T> arg = values.typeOf(site.args.get(0), site.ctx);
        if ("getBean".equals(site.name) && site.argc == 2 && !isClass(arg)) {
            // getBean(name, C.class)
            arg = values.typeOf(site.args.get(1), site.ctx);
        }
        if (isClass(arg)) {
            T named = WrittenTypes.typeArg(arg.get(0), 0);
            return named == null ? List.of() : List.of(named);
        }
        boolean instance = "verify".equals(site.name) || "when".equals(site.name);
        return instance || "spy".equals(site.name) ? arg : List.of();
    }

    private static boolean isClass(List<T> types) {
        return types.size() == 1
                && types.get(0).decl() == null
                && "Class".equals(types.get(0).simple());
    }

    private boolean echoes(Site site) {
        return switch (site.name) {
            case "verify" -> mockito(site) || receiverIs(site, "InOrder");
            case "when" -> stubbed(site.recv);
            case "spy", "mock", "getBean" -> true;
            default -> false;
        };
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

    /** A copy of an array is one of the same type. */
    List<T> copied(Site site) {
        List<T> of = "clone".equals(site.name) ? values.typeOf(site.recv, site.ctx) : List.of();
        return of.size() == 1 && WrittenTypes.ARRAY.equals(of.get(0).simple()) ? of : List.of();
    }

    /**
     * GUESS: a library call no table knows, handed exactly one class literal of a source type,
     * gives a value of that type. A member not declared by it or a source supertype then finds
     * none.
     */
    List<T> fromClassLiteral(Site site) {
        List<T> found = null;
        for (TExpr arg : site.args) {
            if (!(arg instanceof Applied applied) || !"Class".equals(applied.simple())) {
                continue;
            }
            List<T> types = values.typeOf(arg, site.ctx);
            T named =
                    types.size() == 1 && isClass(types)
                            ? WrittenTypes.typeArg(types.get(0), 0)
                            : null;
            if (found != null || named == null || named.decl() == null) {
                return List.of();
            }
            found = List.of(named);
        }
        return found == null ? List.of() : found;
    }
}
