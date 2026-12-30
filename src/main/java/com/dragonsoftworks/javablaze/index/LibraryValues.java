package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.model.TExpr.CallOf;
import com.dragonsoftworks.javablaze.model.TExpr.Implicit;
import com.dragonsoftworks.javablaze.model.TExpr.LambdaParam;
import com.dragonsoftworks.javablaze.model.TExpr.Name;
import com.dragonsoftworks.javablaze.model.TExpr.Super;
import com.dragonsoftworks.javablaze.model.TExpr.Taken;
import com.dragonsoftworks.javablaze.model.TExpr.This;
import com.dragonsoftworks.javablaze.model.TExpr.Unknown;

import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/** Tells a receiver that holds a library value, where a by-name guess would be wrong. */
final class LibraryValues {

    private final TypeScope scope;
    private final ExpressionTypes values;
    private final SiteResolver resolver;

    LibraryValues(TypeScope scope, ExpressionTypes values, SiteResolver resolver) {
        this.scope = Objects.requireNonNull(scope);
        this.values = Objects.requireNonNull(values);
        this.resolver = Objects.requireNonNull(resolver);
    }

    /**
     * A value a chain of calls without arguments takes out of a library type that holds no source
     * type ({@code ex.getBindingResult().getFieldErrors().stream()}): it is no source type either.
     */
    boolean fromLibrary(TExpr e, Ctx ctx, int depth) {
        if (depth > 12) {
            return false;
        }
        if (e instanceof CallOf c) {
            Site s = c.site();
            return s.argc == 0 && !s.methodRef && libraryValue(s.recv, s.ctx, depth + 1);
        }
        if (e instanceof Name n) {
            TExpr local = LocalScopes.at(ctx, n.id(), n.pos());
            if (local instanceof LambdaParam p) {
                return p.wanted() instanceof Taken at
                        && handsElements(at.call().name)
                        && at.call().argc == 1
                        && libraryValue(at.call().recv, at.call().ctx, depth + 1);
            }
            return local instanceof CallOf && fromLibrary(local, ctx, depth + 1);
        }
        return false;
    }

    private boolean libraryValue(TExpr e, Ctx ctx, int depth) {
        if (e instanceof Implicit
                || e instanceof This
                || e instanceof Super
                || e instanceof Unknown) {
            return false;
        }
        List<T> types = values.typeOf(e, ctx);
        return types.isEmpty()
                ? fromLibrary(e, ctx, depth)
                : types.stream()
                        .allMatch(t ->
                                t.decl() == null
                                        && t.args().isEmpty()
                                        && t.simple() != null
                                        && t.simple().length() > 2
                                        && (t.library() == null || !holds(t.library())));
    }

    /** Whether a library type holds values of a type its bare name does not tell. */
    private static boolean holds(FType library) {
        return "Object".equals(library.simple) || !library.typeParams.isEmpty();
    }

    /** Whether a method of a stream, a collection or an optional hands its lambda what it holds. */
    private static boolean handsElements(String method) {
        return Stream.of("java.util.stream.Stream", "java.util.List", "java.util.Optional")
                .map(LibraryTypes::named)
                .anyMatch(t -> hands(t, method));
    }

    private static boolean hands(FType type, String method) {
        return LibraryTypes.methods(type, method).stream()
                        .flatMap(m -> m.paramArgs.stream())
                        .anyMatch(args -> args.stream().anyMatch(type.typeParams::containsKey))
                || type.superPaths.stream()
                        .map(LibraryTypes::named)
                        .anyMatch(up -> up != null && hands(up, method));
    }

    /**
     * A lambda parameter whose type the called source method writes as a library type argument
     * ({@code Consumer<Map.Entry<K, V>>}): it names no source type, so no by-name guess.
     */
    boolean untypedLocal(Name n, Ctx ctx) {
        if (!(LocalScopes.at(ctx, n.id(), n.pos()) instanceof LambdaParam p)
                || !(p.wanted() instanceof Taken at)) {
            return false;
        }
        List<FMethod> called = resolver.resolve(at.call()).candidates();
        if (called.size() != 1 || at.arg() >= called.get(0).paramArgs.size()) {
            return false;
        }
        List<String> args = called.get(0).paramArgs.get(at.arg());
        String arg = p.param() < args.size() ? args.get(p.param()) : null;
        return arg != null
                && !WrittenTypes.allTypeVariables(List.of(new T(arg, null)), ctx.file)
                && scope.typeInScope(arg, ctx.file, ctx.type).isEmpty();
    }
}
