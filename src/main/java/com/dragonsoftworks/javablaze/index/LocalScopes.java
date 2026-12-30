package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.TExpr;

import org.jspecify.annotations.Nullable;

/** A bare name resolved through enclosing contexts' locals before their outer fields. */
final class LocalScopes {

    private LocalScopes() {}

    static @Nullable TExpr at(Ctx ctx, String name, int pos) {
        for (Ctx c = ctx; c != null; c = c.enclosing) {
            TExpr local = c.localAt(name, pos);
            if (local != null) {
                return local;
            }
            if (c.type != null && c.type.member(name) != null) {
                return null;
            }
        }
        return null;
    }

    static boolean is(Ctx ctx, String name, int pos) {
        return at(ctx, name, pos) != null;
    }
}
