package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.model.TExpr.CallOf;
import com.dragonsoftworks.javablaze.model.TExpr.FieldOf;
import com.dragonsoftworks.javablaze.model.TExpr.Implicit;
import com.dragonsoftworks.javablaze.model.TExpr.LambdaParam;
import com.dragonsoftworks.javablaze.model.TExpr.Name;
import com.dragonsoftworks.javablaze.model.TExpr.QName;
import com.dragonsoftworks.javablaze.model.TExpr.Super;
import com.dragonsoftworks.javablaze.model.TExpr.Taken;
import com.dragonsoftworks.javablaze.model.TExpr.This;
import com.dragonsoftworks.javablaze.model.TExpr.Unknown;

import java.util.List;
import java.util.Objects;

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
            if (s.methodRef || (s.argc > 0 && values.namesType(s.recv, s.ctx))) {
                return false;
            }
            boolean bare = s.recv instanceof Implicit || s.recv instanceof This;
            if (bare && undeclaredMethod(s.ctx, s.name)) {
                return true;
            }
            return libraryValue(s.recv, s.ctx, depth + 1);
        }
        if (e instanceof FieldOf f) {
            if (f.recv() instanceof This && undeclaredMember(ctx, f.field())) {
                return true;
            }
            return libraryValue(f.recv(), ctx, depth + 1);
        }
        if (e instanceof QName q && !q.ids().isEmpty()) {
            return libraryValue(new Name(q.ids().get(0), q.pos()), ctx, depth + 1);
        }
        if (e instanceof Name n) {
            TExpr local = LocalScopes.at(ctx, n.id(), n.pos());
            if (local instanceof LambdaParam p) {
                return lambdaParamFromLibrary(p, ctx, depth + 1);
            }
            if (local != null) {
                return libraryValue(local, ctx, depth + 1);
            }
            return undeclaredMember(ctx, n.id());
        }
        return false;
    }

    /** Whether this context or an enclosing one inherits from a type outside the sources. */
    private boolean hasOutsideSuper(Ctx ctx) {
        for (Ctx c = ctx; c != null; c = c.enclosing) {
            if (c.type != null && scope.hasOutsideSuper(c.type)) {
                return true;
            }
        }
        return false;
    }

    /** A field or component of that name declared nowhere in reach, in a class of unknown super. */
    private boolean undeclaredMember(Ctx ctx, String name) {
        if (!hasOutsideSuper(ctx) || ctx.file.staticSingles.containsKey(name)) {
            return false;
        }
        for (Ctx c = ctx; c != null; c = c.enclosing) {
            if (c.type != null && scope.declarer(c.type, name).isPresent()) {
                return false;
            }
        }
        return true;
    }

    /** A method of that name declared nowhere in reach, in a class of unknown super. */
    private boolean undeclaredMethod(Ctx ctx, String name) {
        if (!hasOutsideSuper(ctx) || ctx.file.staticSingles.containsKey(name)) {
            return false;
        }
        for (Ctx c = ctx; c != null; c = c.enclosing) {
            if (c.type != null && declaresMethod(c.type, name)) {
                return false;
            }
        }
        for (FType owner : scope.staticOwnersOf(name, ctx)) {
            if (declaresMethod(owner, name)) {
                return false;
            }
        }
        return true;
    }

    private boolean declaresMethod(FType type, String name) {
        for (FType a : scope.ancestry(type)) {
            for (FMethod m : a.methods) {
                if (m.name.equals(name)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean lambdaParamFromLibrary(LambdaParam p, Ctx ctx, int depth) {
        if (p.wanted() instanceof Taken at) {
            return libraryValue(at.call().recv, at.call().ctx, depth + 1);
        }
        return libraryValue(p.wanted(), ctx, depth + 1);
    }

    private boolean libraryValue(TExpr e, Ctx ctx, int depth) {
        if (depth > 12
                || e instanceof Implicit
                || e instanceof This
                || e instanceof Super
                || e instanceof Unknown) {
            return false;
        }
        List<T> types = values.typeOf(e, ctx);
        return types.isEmpty()
                ? fromLibrary(e, ctx, depth)
                : types.stream().allMatch(t -> libraryType(t, ctx));
    }

    private boolean libraryType(T t, Ctx ctx) {
        if (t.decl() != null || t.simple() == null) {
            return false;
        }
        if (t.library() != null) {
            return t.args().isEmpty() && !holds(t.library());
        }
        return (t.args().isEmpty() && t.simple().length() > 2)
                || importedFromMissing(t.simple(), ctx);
    }

    private boolean importedFromMissing(String simple, Ctx ctx) {
        String single = ctx.file.single.get(simple);
        if (single != null) {
            int dot = single.lastIndexOf('.');
            String pkg = dot > 0 ? single.substring(0, dot) : "";
            if (!pkg.isEmpty() && !scope.hasPackage(pkg)) {
                return true;
            }
        }
        for (String pkg : ctx.file.demand) {
            if (!scope.hasPackage(pkg)) {
                return true;
            }
        }
        return false;
    }

    /** Whether a library type holds values of a type its bare name does not tell. */
    private static boolean holds(FType library) {
        return "Object".equals(library.simple) || !library.typeParams.isEmpty();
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
