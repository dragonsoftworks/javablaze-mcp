package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.MemberUse;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** The type that declares the member a written name refers to. */
final class MemberOwners {

    private final TypeScope scope;
    private final FieldTypes fields;
    private final ExpressionTypes values;

    MemberOwners(TypeScope scope, FieldTypes fields, ExpressionTypes values) {
        this.scope = Objects.requireNonNull(scope);
        this.fields = Objects.requireNonNull(fields);
        this.values = Objects.requireNonNull(values);
    }

    private final Map<MemberUse, List<FType>> ownerMemo = new IdentityHashMap<>();

    /** The types whose declared member a written name is, nearest declaration; none = silence. */
    List<FType> memberOwners(MemberUse u) {
        List<FType> hit = ownerMemo.get(u);
        if (hit == null) {
            hit = new ArrayList<>();
            if (u.owner() == null) {
                bareOwners(u, hit);
            } else {
                for (T t : values.typeOf(u.owner(), u.ctx())) {
                    declarer(t.decl(), u.name(), hit);
                }
            }
            ownerMemo.put(u, hit);
        }
        return hit;
    }

    private void bareOwners(MemberUse u, List<FType> out) {
        for (FType t = u.ctx().type; t != null && out.isEmpty(); t = t.outer) {
            declarer(t, u.name(), out);
        }
        for (FType o :
                out.isEmpty() ? fields.staticOwnersOf(u.name(), u.ctx()) : List.<FType>of()) {
            declarer(o, u.name(), out);
        }
    }

    private void declarer(FType t, String name, List<FType> out) {
        if (t == null) {
            return;
        }
        for (FType a : scope.ancestry(t)) {
            if (a.member(name) != null) {
                if (!out.contains(a)) {
                    out.add(a);
                }
                return;
            }
        }
    }
}
