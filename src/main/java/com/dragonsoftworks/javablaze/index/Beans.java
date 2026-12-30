package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.rules.spring.SpringRules;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** The beans Spring registers, and which of them it puts in a field. */
final class Beans {

    private final SourceIndex index;
    private final TypeScope scope;
    private final ExpressionTypes values;
    private List<Bean> all;

    Beans(SourceIndex index, TypeScope scope, ExpressionTypes values) {
        this.index = Objects.requireNonNull(index);
        this.scope = Objects.requireNonNull(scope);
        this.values = Objects.requireNonNull(values);
    }

    /** A class with a stereotype or a {@code @Bean} method; optional under a condition. */
    private record Bean(FType type, Set<String> names, boolean primary, boolean optional) {}

    /**
     * Whether a field holds a bean that is no {@code type}: the one its qualifier names, else the
     * {@code @Primary} one of the field's type. False when that is not certain.
     */
    boolean otherThan(FType type, FType declaring, String field) {
        String wire = declaring.wires.get(field);
        if (wire != null) {
            List<Bean> named = all().stream().filter(b -> b.names().contains(wire)).toList();
            return !named.isEmpty() && named.stream().noneMatch(b -> mayBe(b, type));
        }
        FMember member = declaring.member(field);
        if (member == null || member.type() == null || !injected(declaring, member)) {
            return false;
        }
        List<FType> written = scope.named(member.type(), declaring.file, declaring);
        if (written.size() != 1) {
            return false;
        }
        List<Bean> primary =
                all().stream()
                        .filter(b -> b.primary() && scope.isSubtype(b.type(), written.get(0)))
                        .toList();
        return primary.size() == 1 && !primary.get(0).optional() && !mayBe(primary.get(0), type);
    }

    /** Spring fills a field that asks for it, and one a bean leaves for its constructor. */
    private static boolean injected(FType declaring, FMember field) {
        return field.annotationLines().keySet().stream().anyMatch(SpringRules.INJECTORS::contains)
                || declaring.injectedFields.contains(field.name())
                || declaring.beanName != null && !declaring.initialized.contains(field.name());
    }

    private boolean mayBe(Bean bean, FType type) {
        return scope.isSubtype(bean.type(), type) || scope.isSubtype(type, bean.type());
    }

    private synchronized List<Bean> all() {
        if (all == null) {
            List<Bean> out = new ArrayList<>();
            index.typesBySimple.values().forEach(ts -> ts.forEach(t -> add(t, out)));
            all = List.copyOf(out);
        }
        return all;
    }

    private void add(FType t, List<Bean> out) {
        if (t.file.test) {
            // a fake that only the tests register
            return;
        }
        if (t.beanName != null) {
            Set<String> names = t.beanNames.isEmpty() ? Set.of(t.beanName) : t.beanNames;
            out.add(bean(t, names, t.annotations, false));
        }
        for (FMethod m : t.methods) {
            List<String> names = t.beanMethods.get(m.name);
            if (names == null || m.ret == null) {
                continue;
            }
            FType made = madeBy(t, m);
            if (made != null) {
                out.add(
                        bean(
                                made,
                                new LinkedHashSet<>(names),
                                m.annotations,
                                optional(t.annotations)));
            }
        }
    }

    /** The one class every return of a {@code @Bean} method has, else its return type. */
    private @Nullable FType madeBy(FType owner, FMethod m) {
        Set<FType> made = new HashSet<>();
        for (FMethod.Returned r : m.returned) {
            List<T> types = values.typeOf(r.value(), r.ctx());
            made.add(types.size() == 1 ? types.get(0).decl() : null);
        }
        if (made.size() == 1 && !made.contains(null)) {
            return made.iterator().next();
        }
        List<FType> declared = scope.named(m.ret, owner.file, owner);
        return declared.size() == 1 ? declared.get(0) : null;
    }

    private static Bean bean(
            FType type, Set<String> names, Set<String> annotations, boolean optional) {
        return new Bean(
                type,
                names,
                annotations.contains(SpringRules.PRIMARY),
                optional || optional(annotations));
    }

    private static boolean optional(Set<String> annotations) {
        return annotations.stream()
                .anyMatch(a -> "Profile".equals(a) || a.startsWith("Conditional"));
    }
}
