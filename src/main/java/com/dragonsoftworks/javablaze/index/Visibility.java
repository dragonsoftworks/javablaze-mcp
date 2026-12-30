package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.Access;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Site;

import java.util.Objects;
import java.util.stream.Stream;

/** Which declarations a call site may name, by their access. */
final class Visibility {

    private final TypeScope scope;

    Visibility(TypeScope scope) {
        this.scope = Objects.requireNonNull(scope);
    }

    /** Whether the site can name the method and every type around it. */
    boolean reachable(FMethod m, Site s) {
        return visible(m, s) && typeReachable(m.owner, s);
    }

    /** Whether the site can name the method on a type it has, wherever that type is declared. */
    boolean visible(FMethod m, Site s) {
        return memberReachable(m.access, m.owner, s);
    }

    private boolean typeReachable(FType type, Site s) {
        return around(type)
                .allMatch(t -> memberReachable(t.access, t.outer == null ? t : t.outer, s));
    }

    private boolean memberReachable(Access access, FType owner, Site s) {
        if (access == null) {
            return true;
        }
        return switch (access) {
            case PUBLIC -> true;
            case PRIVATE -> sameOutermost(s.ctx.type, owner);
            case PACKAGE -> samePackage(owner, s);
            case PROTECTED ->
                    samePackage(owner, s)
                            || owner != null
                                    && around(s.ctx.type).anyMatch(t -> scope.isSubtype(t, owner));
        };
    }

    private static boolean sameOutermost(FType site, FType owner) {
        FType top = around(site).reduce((inner, outer) -> outer).orElse(null);
        return top != null && top == around(owner).reduce((inner, outer) -> outer).orElse(null);
    }

    private static boolean samePackage(FType owner, Site s) {
        return owner != null && owner.file != null && owner.file.pkg.equals(s.ctx.file.pkg);
    }

    /** The type and those it is nested in, inner first. */
    private static Stream<FType> around(FType type) {
        return Stream.iterate(type, Objects::nonNull, t -> t.outer);
    }
}
