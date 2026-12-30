package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.Res;
import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr.Implicit;
import com.dragonsoftworks.javablaze.model.TExpr.Name;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** The one target of a call site, memoised. */
final class CallTargets {

    private final SourceIndex index;
    private final TypeScope scope;
    private final ExpressionTypes values;
    private final MethodSearch methods;
    private final NameGuess guess;
    private final LibraryValues libraries;

    CallTargets(SourceIndex index, TypeScope scope, ExpressionTypes values, MethodSearch methods) {
        this.index = Objects.requireNonNull(index);
        this.scope = Objects.requireNonNull(scope);
        this.values = Objects.requireNonNull(values);
        this.methods = Objects.requireNonNull(methods);
        this.guess = new NameGuess(index, methods, scope);
        this.libraries = new LibraryValues(scope, values, this::resolve);
    }

    private final Map<Site, Res> memo = new IdentityHashMap<>();

    private final Set<Site> active = Collections.newSetFromMap(new IdentityHashMap<>());

    Res resolve(Site s) {
        Res hit = memo.get(s);
        if (hit != null) {
            return hit;
        }
        if (!active.add(s)) {
            return new Res(List.of(), "cycle");
        }
        Res r;
        try {
            r = guessedAccessor(s, compute(s));
        } finally {
            active.remove(s);
        }
        memo.put(s, r);
        return r;
    }

    /**
     * isGuessedRecordAccessor: a by-name or nearest-owner guess that lands on an implicit record
     * accessor counts only inside that record.
     */
    private static Res guessedAccessor(Site s, Res r) {
        if (r.candidates().size() != 1 || !(r.how().isEmpty() || "exact-match".equals(r.how()))) {
            return r;
        }
        FMethod m = r.candidates().get(0);
        if (!m.recordAccessor) {
            return r;
        }
        FType rec = m.owner;
        boolean inside =
                rec.file == s.ctx.file && rec.firstLine <= s.line && rec.lastLine >= s.line;
        return inside ? r : new Res(List.of(), ReceiverTyping.GUESS);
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
                    : guess.byNameOnly(s, NameGuess.recvText(s.recv));
        }
        return computeTyped(s, types);
    }

    /** matchByExactName + matchEnclosingScopeMember: nearest enclosing owner wins, one target. */
    private Res computeImplicit(Site s) {
        boolean library = false;
        for (FType t = s.ctx.type; t != null; t = t.outer) {
            FMethod m = methods.onType(t, s, 0);
            if (m != null) {
                return one(m, "exact-match");
            }
            library |= scope.librarySupertypeCall(t, s.name);
        }
        // a single-member static import names the method: a library supertype guess does not
        // override it
        boolean single = s.ctx.file.staticMembers.containsKey(s.name);
        if (library && !single) {
            return new Res(List.of(), "library");
        }
        FMethod imported = staticImportTarget(s);
        if (library && imported == null) {
            return new Res(List.of(), "library");
        }
        return imported != null ? one(imported, "import") : guess.byNameOnly(s, null);
    }

    private FMethod staticImportTarget(Site s) {
        Ctx ctx = s.ctx;
        String owner = ctx.file.staticMembers.get(s.name);
        List<String> owners =
                owner != null ? List.of(owner) : new ArrayList<>(ctx.file.staticOwners);
        for (String o : owners) {
            for (FType d : scope.typeInScopeStatic(o, ctx)) {
                FMethod m = methods.onType(d, s, 0);
                if (m != null) {
                    return m;
                }
            }
        }
        return null;
    }

    private Res computeTyped(Site s, List<T> types) {
        for (T t : types) {
            FMethod m = onReceiverType(t, s);
            if (m != null) {
                return one(m, "receiver type");
            }
        }
        if (types.stream()
                .anyMatch(t -> t.decl() != null && scope.librarySupertypeCall(t.decl(), s.name))) {
            return new Res(List.of(), "library");
        }
        // a source type without the method says so (an enum's name()): another type's is no answer;
        // a type variable (E, T2, ID) is no known type: the by-name strategies decide
        return WrittenTypes.allTypeVariables(types, s.ctx.file)
                ? guess.byNameOnly(s, NameGuess.recvText(s.recv))
                : new Res(List.of(), "outside sources");
    }

    /** javaTypeRef: a source type out of scope (e.g. nested) still names the type. */
    private FMethod onReceiverType(T t, Site s) {
        if (t.decl() != null) {
            return methods.onType(t.decl(), s, 0);
        }
        if (index.types(t.simple()).size() == 1 && !s.ctx.file.single.containsKey(t.simple())) {
            return methods.onName(t.simple(), s, 0, new HashSet<>());
        }
        return null;
    }

    static Res one(FMethod m, String how) {
        return new Res(List.of(m), how);
    }
}
