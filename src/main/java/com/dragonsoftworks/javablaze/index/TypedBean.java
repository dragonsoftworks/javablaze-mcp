package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.Bean;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/** A {@link Bean} over the typing of expressions: scopes, written types and type arguments. */
final class TypedBean implements Bean {

    /** The parts of the typing a bean reads. */
    record Typing(
            TypeScope scope, WrittenTypes written, TypeArguments arguments, FieldTypes fields) {

        /** The bean the types stand for: the only one, a source type, of an array its element. */
        Optional<Bean> only(List<T> types) {
            T t = types.size() == 1 ? types.get(0) : null;
            while (t != null && WrittenTypes.ARRAY.equals(t.simple())) {
                t = WrittenTypes.typeArg(t, 0);
            }
            return t == null || t.decl() == null
                    ? Optional.empty()
                    : Optional.of(new TypedBean(this, t));
        }
    }

    private final Typing typing;
    private final T self;
    private List<Bean> ancestry;

    TypedBean(Typing typing, T self) {
        this.typing = Objects.requireNonNull(typing);
        this.self = Objects.requireNonNull(self);
    }

    @Override
    public FType type() {
        return self.decl();
    }

    @Override
    public List<Bean> ancestry() {
        if (ancestry == null) {
            List<Bean> found = new ArrayList<>();
            Set<FType> seen = new HashSet<>(Set.of(type()));
            Deque<TypedBean> open = new ArrayDeque<>(List.of(this));
            while (!open.isEmpty()) {
                TypedBean next = open.poll();
                found.add(next);
                next.supertypes().stream().filter(up -> seen.add(up.type())).forEach(open::add);
            }
            ancestry = found;
        }
        return ancestry;
    }

    private List<TypedBean> supertypes() {
        List<TypedBean> out = new ArrayList<>();
        for (int i = 0; i < type().supers.size(); i++) {
            List<FType> named = typing.scope.superType(type(), i);
            if (named.size() == 1) {
                FType up = named.get(0);
                out.add(
                        new TypedBean(
                                typing,
                                new T(up.simple, up, typing.arguments.toSupertype(self, i))));
            }
        }
        return out;
    }

    @Override
    public Optional<Bean> libraryArgument(Set<String> supertypes) {
        for (int i = 0; i < type().supers.size(); i++) {
            if (supertypes.contains(type().supers.get(i))
                    && !type().superArgs.get(i).isEmpty()
                    && typing.scope.superType(type(), i).isEmpty()) {
                return typing.only(typing.arguments.toSupertype(self, i).subList(0, 1));
            }
        }
        return Optional.empty();
    }

    @Override
    public List<Property> fields() {
        return type().members.stream()
                .filter(m -> !type().statics.contains(m.name()))
                .map(this::field)
                .toList();
    }

    @Override
    public Optional<Property> property(String name) {
        return ownField(m -> m.name().equals(name)).or(() -> accessor(name));
    }

    @Override
    public Optional<Property> propertyIgnoringCase(String name) {
        return property(name).or(() -> ownField(m -> m.name().equalsIgnoreCase(name)));
    }

    private Optional<Property> ownField(Predicate<FMember> wanted) {
        return type().members.stream()
                .filter(m -> !type().statics.contains(m.name()))
                .filter(wanted)
                .findFirst()
                .map(this::field);
    }

    private Property field(FMember m) {
        return new Property(this, m, null);
    }

    private Optional<Property> accessor(String name) {
        if (name.isEmpty()) {
            return Optional.empty();
        }
        String cap = Character.toUpperCase(name.charAt(0)) + name.substring(1);
        Set<String> getters = Set.of("get" + cap, "is" + cap);
        return type().methods.stream()
                .filter(m ->
                        m.params.isEmpty()
                                ? m.ret != null && getters.contains(m.name)
                                : m.params.size() == 1 && m.name.equals("set" + cap))
                .findFirst()
                .map(m -> new Property(this, null, m));
    }

    @Override
    public Optional<Bean> typeOf(Property property) {
        FMethod accessor = property.accessor();
        if (accessor != null) {
            return accessor.params.isEmpty() ? returned(accessor) : parameter(accessor, 0);
        }
        return typing.fields.fieldTypeIn(self, property.member().name()).flatMap(typing::only);
    }

    @Override
    public Optional<Bean> returned(FMethod method) {
        return written(method.ret, method.retArgs, method);
    }

    @Override
    public Optional<Bean> parameter(FMethod method, int at) {
        String path =
                at < method.paramPaths.size() ? method.paramPaths.get(at) : method.params.get(at);
        return written(path, method.argsOf(at), method);
    }

    private Optional<Bean> written(String name, List<String> args, FMethod method) {
        return typing.only(
                typing.written.declared(
                        name,
                        args,
                        new Ctx(type().file, type(), method),
                        typing.arguments.of(self, type())));
    }
}
