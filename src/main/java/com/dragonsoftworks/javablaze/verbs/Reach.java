package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.model.MemberUse;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TypeUse;

import java.util.List;

/**
 * One row of {@code used_by}: where it is, who, how deep, and the tag that says how far it is
 * trusted.
 */
record Reach(
        String file,
        int line,
        String who,
        int depth,
        String how,
        boolean fold,
        List<Integer> also) {

    Reach(String file, int line, String who, int depth, String how) {
        this(file, line, who, depth, how, false, List.of());
    }

    Reach(String file, int line, String who, int depth, String how, boolean fold) {
        this(file, line, who, depth, how, fold, List.of());
    }

    static Reach at(Site s, int depth, String how) {
        return new Reach(Lookup.rel(s.ctx.file.path), s.line, Lookup.who(s.ctx), depth, how, true);
    }

    static Reach at(TypeUse u, String how) {
        return new Reach(
                Lookup.rel(u.ctx().file.path), u.line(), Lookup.who(u.ctx()), 1, how, true);
    }

    static Reach at(MemberUse u, String how) {
        return new Reach(
                Lookup.rel(u.ctx().file.path), u.line(), Lookup.who(u.ctx()), 1, how, true);
    }
}
