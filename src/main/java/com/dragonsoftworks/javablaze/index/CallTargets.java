package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.Res;
import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr.Implicit;
import com.dragonsoftworks.javablaze.model.TExpr.Name;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/** The one target of a call site, memoised. */
final class CallTargets {

    private final TypeScope scope;
    private final ExpressionTypes values;
    private final MethodSearch methods;
    private final NameGuess guess;
    private final LibraryValues libraries;

    CallTargets(
            SourceIndex index,
            TypeScope scope,
            ExpressionTypes values,
            MethodSearch methods,
            Once.Depth depth) {
        this.known = new Once<>(depth, new Res(List.of(), "cycle"));
        this.scope = Objects.requireNonNull(scope);
        this.values = Objects.requireNonNull(values);
        this.methods = Objects.requireNonNull(methods);
        this.guess = new NameGuess(index, scope);
        this.libraries = new LibraryValues(scope, values, this::resolve);
    }

    private final Once<Site, Res> known;

    Res resolve(Site s) {
        return known.of(s, this::compute);
    }

    private Res compute(Site s) {
        Ctx ctx = s.ctx;
        if (s.recv instanceof Implicit) {
            return computeImplicit(s);
        }
        List<T> types = values.typeOf(s.recv, ctx);
        if (types.isEmpty()) {
            // a lambda parameter typed by a library type argument: no by-name guess
            return (s.recv instanceof Name n && libraries.untypedLocal(n, ctx))
                            || libraries.fromLibrary(s.recv, ctx, 0)
                    ? new Res(List.of(), ReceiverTyping.GUESS)
                    : /* GUESS */ guess.byNameOnly(s, NameGuess.recvText(s.recv));
        }
        return computeTyped(s, types);
    }

    /** matchByExactName + matchEnclosingScopeMember: nearest enclosing owner wins, one target. */
    private Res computeImplicit(Site s) {
        boolean library = false;
        for (FType t = s.ctx.type; t != null; t = t.outer) {
            MethodSearch.Choice m = methods.onType(t, s);
            if (m != null) {
                return m.as("exact-match");
            }
            library |= scope.librarySupertypeCall(t, s.name);
        }
        // a single-member static import names the method: a library supertype guess does not
        // override it
        boolean single = s.ctx.file.staticSingles.containsKey(s.name);
        if (library && !single) {
            return new Res(List.of(), "library");
        }
        MethodSearch.Choice imported = staticImportTarget(s);
        if (library && imported == null) {
            return new Res(List.of(), "library");
        }
        return imported != null ? imported.as("import") : new Res(List.of(), ReceiverTyping.GUESS);
    }

    private MethodSearch.@Nullable Choice staticImportTarget(Site s) {
        return methods.onTypes(scope.staticOwnersOf(s.name, s.ctx), s);
    }

    private Res computeTyped(Site s, List<T> types) {
        for (T t : types) {
            // a name that is no source type in scope is a library's, whoever shares its simple name
            MethodSearch.Choice m = t.decl() == null ? null : methods.onType(t.decl(), s);
            if (m != null) {
                return m.as("receiver type");
            }
        }
        if (types.stream()
                .anyMatch(t -> t.decl() != null && scope.librarySupertypeCall(t.decl(), s.name))) {
            return new Res(List.of(), "library");
        }
        // a source type without the method says so (an enum's name()): another type's is no answer;
        // a type variable (E, T2, ID) is no known type: the by-name strategies decide
        return WrittenTypes.allTypeVariables(types, s.ctx.file)
                ? /* GUESS */ guess.byNameOnly(s, NameGuess.recvText(s.recv))
                : new Res(List.of(), "outside sources");
    }

    static Res one(FMethod m, String how) {
        return new Res(List.of(m), how);
    }
}
