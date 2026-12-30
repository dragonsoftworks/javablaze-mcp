package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.rules.support.Names;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** The declared types of fields, and which type in reach declares a name. */
final class FieldTypes {

    private final SourceIndex index;
    private final TypeScope scope;
    private final WrittenTypes written;
    private final TypeArguments arguments;

    FieldTypes(SourceIndex index, TypeScope scope, WrittenTypes written, TypeArguments arguments) {
        this.index = Objects.requireNonNull(index);
        this.scope = Objects.requireNonNull(scope);
        this.written = Objects.requireNonNull(written);
        this.arguments = Objects.requireNonNull(arguments);
    }

    List<T> fieldOf(List<T> owners, String field) {
        List<T> out = new ArrayList<>();
        for (T o : owners) {
            Optional<List<T>> f = fieldTypeIn(o, field);
            if (f.isPresent()) {
                out.addAll(f.orElseThrow());
            } else if (o.decl() != null) {
                // a nested type named like the segment
                for (FType n : index.types(field)) {
                    if (n.outer == o.decl()) {
                        out.add(new T(n.simple, n, o.args()));
                    }
                }
            }
        }
        return out;
    }

    /** The inner types of the owners named so, carrying their outer arguments and own. */
    List<T> nested(List<T> owners, String name, List<String> args, Ctx ctx) {
        List<T> out = new ArrayList<>();
        String simple = Names.simple(name);
        for (T o : owners) {
            if (o.decl() == null) {
                continue;
            }
            List<FType> outers = scope.ancestry(o.decl());
            for (FType n : index.types(simple)) {
                if (outers.contains(n.outer)) {
                    List<T> all = new ArrayList<>(o.args());
                    for (String a : args) {
                        all.add(
                                written.argument(
                                        a, ctx.method, ctx.file, ctx.type, Substitution.NONE));
                    }
                    out.add(new T(n.simple, n, all));
                }
            }
        }
        return out;
    }

    /** The type of a record's component at that place. */
    List<T> component(List<T> records, int at) {
        if (records.size() != 1 || records.get(0).decl() == null) {
            return List.of();
        }
        FType type = records.get(0).decl();
        List<String> names = type.components();
        return at < names.size() ? fieldOf(records, names.get(at)) : List.of();
    }

    /** Empty when neither the type nor a known supertype, a library's too, declares the field. */
    Optional<List<T>> fieldTypeIn(T owner, String field) {
        return Optional.ofNullable(owner.decl())
                .flatMap(d -> scope.declarer(d, field))
                .map(a -> typeDeclared(a, field, arguments.of(owner, a)))
                .or(() -> libraryField(owner, field));
    }

    private Optional<List<T>> libraryField(T owner, String field) {
        return arguments
                .lineage(owner)
                .filter(t -> t.decl() == null)
                .flatMap(t ->
                        LibraryTypes.field(t.type(), field).stream()
                                .map(written -> typeWritten(t, written)))
                .findFirst();
    }

    private List<T> typeWritten(T owner, String type) {
        return written.declared(
                WrittenTypes.head(type),
                WrittenTypes.arguments(type),
                new Ctx(owner.type().file, owner.type(), null),
                TypeArguments.bound(owner));
    }

    private List<T> typeDeclared(FType a, String field, Substitution known) {
        String ty = a.member(field).type();
        if (ty == null) {
            return enumConstantType(a);
        }
        return written.declared(ty, a.member(field).args(), new Ctx(a.file, a, null), known);
    }

    /** An enum constant (its member type is null) is of its enum's type. */
    private static List<T> enumConstantType(FType owner) {
        return owner.isEnum ? List.of(new T(owner.simple, owner)) : List.of();
    }

    FType fieldOwner(String id, Ctx ctx) {
        for (FType t = ctx.type; t != null; t = t.outer) {
            if (scope.declarer(t, id).isPresent()
                    || libraryField(new T(t.simple, t), id).isPresent()) {
                return t;
            }
        }
        return null;
    }
}
