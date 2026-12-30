package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.Bean;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;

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
            return bean(t);
        }

        /**
         * The bean the types stand for: the only one, a source type, of an array, a collection or a
         * map its element.
         */
        Optional<Bean> element(List<T> types) {
            T t = types.size() == 1 ? types.get(0) : null;
            while (t != null) {
                if (WrittenTypes.ARRAY.equals(t.simple())) {
                    t = WrittenTypes.typeArg(t, 0);
                } else if (t.decl() == null && !t.args().isEmpty()) {
                    t = t.args().getLast();
                } else {
                    break;
                }
            }
            return bean(t);
        }

        private Optional<Bean> bean(T t) {
            return t == null || t.decl() == null
                    ? Optional.empty()
                    : Optional.of(new TypedBean(this, t));
        }
    }

    private final Typing typing;
    private final T self;
    private List<TypedBean> lineage;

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
        return List.copyOf(lineage());
    }

    private List<TypedBean> lineage() {
        if (lineage == null) {
            List<TypedBean> found = new ArrayList<>();
            Set<FType> seen = new HashSet<>(Set.of(type()));
            Deque<TypedBean> open = new ArrayDeque<>(List.of(this));
            while (!open.isEmpty()) {
                TypedBean next = open.poll();
                found.add(next);
                next.supertypes().stream().filter(up -> seen.add(up.type())).forEach(open::add);
            }
            lineage = found;
        }
        return lineage;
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
        Set<String> names = new HashSet<>();
        return allFields().filter(p -> names.add(p.member().name())).toList();
    }

    private Stream<Property> allFields() {
        return ancestry().stream()
                .flatMap(t ->
                        t.type().members.stream()
                                .filter(m -> !t.type().statics.contains(m.name()))
                                .map(m -> new Property(t, m, null)));
    }

    @Override
    public Optional<Property> property(String name) {
        return allFields()
                .filter(p -> p.member().name().equals(name))
                .findFirst()
                .or(() -> accessor(name));
    }

    @Override
    public Optional<Property> propertyIgnoringCase(String name) {
        return property(name)
                .or(() ->
                        allFields()
                                .filter(p -> p.member().name().equalsIgnoreCase(name))
                                .findFirst());
    }

    @Override
    public List<Declared> methods() {
        List<Declared> out = new ArrayList<>();
        Set<Signature> seen = new HashSet<>();
        for (TypedBean t : lineage()) {
            for (FMethod m : t.type().methods) {
                if (seen.add(t.signature(m))) {
                    out.add(new Declared(t, m));
                }
            }
        }
        return out;
    }

    /** What two declarations of one method share, type variables filled in. */
    private record Signature(String name, List<List<T>> params) {}

    private Signature signature(FMethod m) {
        return new Signature(
                m.name, IntStream.range(0, m.params.size()).mapToObj(i -> types(m, i)).toList());
    }

    private Optional<Property> accessor(String name) {
        if (name.isEmpty()) {
            return Optional.empty();
        }
        String cap = Character.toUpperCase(name.charAt(0)) + name.substring(1);
        Set<String> getters = Set.of("get" + cap, "is" + cap);
        return ancestry().stream()
                .flatMap(t -> t.type().methods.stream().map(m -> new Property(t, null, m)))
                .filter(p -> reads(p.accessor(), getters, "set" + cap))
                .findFirst();
    }

    private static boolean reads(FMethod m, Set<String> getters, String setter) {
        return m.params.isEmpty()
                ? m.ret != null && getters.contains(m.name)
                : m.params.size() == 1 && m.name.equals(setter);
    }

    @Override
    public Optional<Bean> typeOf(Property property) {
        return typing.only(types(property));
    }

    @Override
    public Optional<Bean> heldBy(Property property) {
        List<T> types = types(property);
        // the elements of a collection and the values of a map are the last type argument
        while (types.size() == 1
                && types.get(0) != null
                && types.get(0).decl() == null
                && !types.get(0).args().isEmpty()) {
            types = Collections.singletonList(types.get(0).args().getLast());
        }
        return typing.only(types);
    }

    List<T> types(Property property) {
        FMethod accessor = property.accessor();
        if (accessor == null) {
            return typing.fields.fieldTypeIn(self, property.member().name()).orElseGet(List::of);
        }
        return accessor.params.isEmpty()
                ? types(accessor.ret, accessor.retArgs, accessor)
                : types(accessor, 0);
    }

    @Override
    public Optional<Bean> returned(FMethod method) {
        return typing.element(types(method.ret, method.retArgs, method));
    }

    @Override
    public Optional<Bean> parameter(FMethod method, int at) {
        return typing.element(types(method, at));
    }

    List<T> returnTypes(FMethod method) {
        return method.ret == null ? List.of() : types(method.ret, method.retArgs, method);
    }

    List<T> types(FMethod method, int param) {
        List<String> paths = method.paramPaths.isEmpty() ? method.params : method.paramPaths;
        return types(paths.get(param), method.argsOf(param), method);
    }

    private List<T> types(String written, List<String> args, FMethod method) {
        return typing.written.declared(
                written,
                args,
                new Ctx(type().file, type(), method),
                typing.arguments.of(self, type()));
    }
}
