package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FType;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** The declared types of fields, and which type in reach declares a name. */
final class FieldTypes {

    private final SourceIndex index;
    private final TypeScope scope;
    private final WrittenTypes written;

    FieldTypes(SourceIndex index, TypeScope scope, WrittenTypes written) {
        this.index = Objects.requireNonNull(index);
        this.scope = Objects.requireNonNull(scope);
        this.written = Objects.requireNonNull(written);
    }

    List<T> fieldOf(List<T> owners, String field) {
        List<T> out = new ArrayList<>();
        for (T o : owners) {
            if (o.decl() == null) {
                continue;
            }
            Optional<List<T>> f = fieldTypeIn(o.decl(), field);
            if (f.isPresent()) {
                out.addAll(f.orElseThrow());
            } else {
                // a nested type named like the segment
                for (FType n : index.types(field)) {
                    if (n.outer == o.decl()) {
                        out.add(new T(n.simple, n));
                    }
                }
            }
        }
        return out;
    }

    /** Empty when no ancestor declares the field. */
    Optional<List<T>> fieldTypeIn(FType owner, String field) {
        for (FType a : scope.ancestry(owner)) {
            if (a.member(field) != null) {
                String ty = a.member(field).type();
                if (ty == null) {
                    return Optional.of(enumConstantType(a));
                }
                List<T> held = written.resolveName(ty, new Ctx(a.file, a, null));
                return Optional.of(written.withArgs(held, a.member(field).args(), a.file, a));
            }
        }
        return Optional.empty();
    }

    /** An enum constant (its member type is null) is of its enum's type. */
    private static List<T> enumConstantType(FType owner) {
        return owner.isEnum ? List.of(new T(owner.simple, owner)) : List.of();
    }

    FType fieldOwner(String id, Ctx ctx) {
        for (FType t = ctx.type; t != null; t = t.outer) {
            if (fieldTypeIn(t, id).isPresent()) {
                return t;
            }
        }
        return null;
    }

    /**
     * The types a static import brings the name from: the single import, else every on-demand one.
     */
    List<FType> staticOwnersOf(String id, Ctx ctx) {
        String owner = ctx.file.staticMembers.get(id);
        List<String> owners =
                owner != null ? List.of(owner) : new ArrayList<>(ctx.file.staticOwners);
        List<FType> out = new ArrayList<>();
        owners.forEach(o -> out.addAll(scope.typeInScopeStatic(o, ctx)));
        return out;
    }
}
