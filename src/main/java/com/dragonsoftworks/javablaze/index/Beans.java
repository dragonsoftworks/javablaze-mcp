package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.Qualifiers.BeanNames;
import com.dragonsoftworks.javablaze.index.Qualifiers.Mark;
import com.dragonsoftworks.javablaze.index.Qualifiers.Match;
import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Marker;
import com.dragonsoftworks.javablaze.rules.spring.SpringRules;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** The beans Spring registers, and which of them it puts in a field. */
final class Beans {

    private final SourceIndex index;
    private final TypeScope scope;
    private final ExpressionTypes values;
    private final WrittenTypes written;
    private final TypeArguments arguments;
    private final Qualifiers qualifiers;
    private final Map<FMember, List<Bean>> held = new IdentityHashMap<>();
    private List<Bean> all;

    Beans(
            SourceIndex index,
            TypeScope scope,
            ExpressionTypes values,
            WrittenTypes written,
            TypeArguments arguments) {
        this.index = Objects.requireNonNull(index);
        this.scope = Objects.requireNonNull(scope);
        this.values = Objects.requireNonNull(values);
        this.written = Objects.requireNonNull(written);
        this.arguments = Objects.requireNonNull(arguments);
        this.qualifiers = new Qualifiers(scope);
    }

    /**
     * A class with a stereotype, or what a {@code @Bean} method of {@code factory} makes; optional
     * when a condition or the bean's own annotation may leave it out, ranked when it goes before or
     * behind others.
     */
    private record Bean(
            FType type,
            @Nullable FType factory,
            BeanNames names,
            List<Mark> marks,
            boolean primary,
            boolean optional,
            boolean ranked) {

        /** Whether Spring passes the bean over when it fills a field of that class. */
        boolean selfOf(FType declaring) {
            return type == declaring || factory == declaring;
        }
    }

    /**
     * Whether a field holds a bean that is no {@code type}: the one its qualifiers ask for, else
     * the {@code @Primary} one of the field's type, else the one of its name. False when that is
     * not certain.
     */
    boolean otherThan(FType type, FType declaring, String field) {
        FMember member = declaring.member(field);
        if (member == null || member.type() == null) {
            return false;
        }
        List<Bean> beans = held(declaring, member);
        return !beans.isEmpty() && beans.stream().noneMatch(b -> mayBe(b, type));
    }

    private boolean mayBe(Bean bean, FType type) {
        return scope.isSubtype(bean.type(), type) || scope.isSubtype(type, bean.type());
    }

    /** The beans of which the field holds one; none when that is not certain. */
    private synchronized List<Bean> held(FType declaring, FMember field) {
        List<Bean> known = held.get(field);
        if (known == null) {
            known = asked(declaring, field);
            held.put(field, known);
        }
        return known;
    }

    private List<Bean> asked(FType declaring, FMember field) {
        InjectionPoint point = InjectionPoint.of(declaring, field);
        List<Mark> asked = new ArrayList<>(qualifiers.marks(point.markers(), declaring));
        if (point.byLombok()) {
            // Lombok copies an annotation to the constructor only when its configuration says so
            asked.removeIf(m -> m.type() != null);
        }
        boolean qualified =
                point.resource() != null || asked.stream().anyMatch(qualifiers::qualifies);
        if (!qualified && !point.injected()) {
            return List.of();
        }
        if (declaring.file.test && faked(declaring, field)) {
            return List.of();
        }
        List<Bean> fitting = fitting(declaring, field);
        if (fitting.stream().anyMatch(b -> Qualifiers.shareUnknown(asked, b.marks()))) {
            return List.of();
        }
        List<Bean> beans = others(fitting, declaring);
        List<Bean> left = qualified ? qualified(beans, point, asked) : beans;
        // beans of any type are left when no source declares the field's
        boolean narrow =
                scope.named(field.type(), declaring.file, declaring).size() == 1
                        && (!qualified || surely(left, point, asked));
        List<Bean> one = narrow ? one(left, point, declaring) : List.of();
        return one.isEmpty() && qualified ? left : one;
    }

    /**
     * Whether the tests have a class of the field's type: which beans a test runs with depends on
     * the configuration it asks for, so its field may hold that one.
     */
    private boolean faked(FType declaring, FMember field) {
        List<FType> types = scope.named(field.type(), declaring.file, declaring);
        return types.stream()
                .anyMatch(type ->
                        index.testTypes().anyMatch(t -> t != type && scope.isSubtype(t, type)));
    }

    /** Those that may have the qualifiers; none when no bean surely has them. */
    private List<Bean> qualified(List<Bean> beans, InjectionPoint point, List<Mark> asked) {
        List<Bean> may = beans.stream().filter(b -> match(point, asked, b) != Match.NO).toList();
        return may.stream().anyMatch(b -> match(point, asked, b) == Match.YES) ? may : List.of();
    }

    private boolean surely(List<Bean> beans, InjectionPoint point, List<Mark> asked) {
        return beans.stream().allMatch(b -> match(point, asked, b) == Match.YES);
    }

    private Match match(InjectionPoint point, List<Mark> asked, Bean b) {
        Match match = qualifiers.match(asked, b.marks(), b.names());
        return point.resource() == null ? match : match.and(b.names().match(point.resource()));
    }

    /** The beans that may be of the field's type; all when no source declares it. */
    private List<Bean> fitting(FType declaring, FMember field) {
        List<FType> types = scope.named(field.type(), declaring.file, declaring);
        if (types.size() != 1) {
            return all();
        }
        FType type = types.get(0);
        List<T> wanted =
                written.declared(
                        field.type(),
                        field.args(),
                        new Ctx(declaring.file, declaring, null),
                        Substitution.NONE);
        return all().stream()
                .filter(b -> mayBe(b, type))
                .filter(b -> wanted.size() != 1 || arguments.mayBe(wanted.get(0), type, b.type()))
                .toList();
    }

    /** A class is given itself only when there is no other bean. */
    private static List<Bean> others(List<Bean> beans, FType declaring) {
        List<Bean> others = beans.stream().filter(b -> !b.selfOf(declaring)).toList();
        return others.isEmpty() ? beans : others;
    }

    /**
     * The bean that Spring takes where it fills the field: the only one there is, whatever its
     * name; of several the {@code @Primary} one, else the one with the name of the field or
     * parameter; {@code @Resource} asks for the name first.
     */
    private List<Bean> one(List<Bean> beans, InjectionPoint point, FType declaring) {
        List<Bean> named = beans.stream().filter(b -> named(b, point)).toList();
        List<Bean> primary = beans.stream().filter(Bean::primary).toList();
        boolean byName = primary.isEmpty() && beans.stream().noneMatch(Bean::ranked);
        List<Bean> taken = point.nameFirst() && !named.isEmpty() || byName ? named : primary;
        // a name is known only where it is sure that Spring fills the field
        if (beans.size() == 1 && point.name() != null) {
            taken = beans;
        }
        return taken.size() == 1 && certain(taken.get(0), declaring) ? taken : List.of();
    }

    private static boolean named(Bean bean, InjectionPoint point) {
        return point.name() != null && bean.names().match(Marker.quoted(point.name())) == Match.YES;
    }

    /** A bean of a subclass that inherits the field is not given to itself. */
    private boolean certain(Bean bean, FType declaring) {
        return !bean.optional() && !scope.isSubtype(bean.type(), declaring);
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
            out.add(bean(t, null, names(t), classMarks(t)));
        }
        t.methods.stream()
                .filter(m -> m.annotations.contains(SpringRules.BEAN) && m.ret != null)
                .forEach(m -> addMade(t, m, out));
    }

    private void addMade(FType factory, FMethod m, List<Bean> out) {
        FType made = madeBy(factory, m);
        if (made == null) {
            return;
        }
        List<Mark> marks = qualifiers.marks(m.markers, factory);
        // a qualifier of the class counts where the method has none of its kind
        List<Mark> ofClass =
                classMarks(made).stream()
                        .filter(qualifiers::qualifies)
                        .filter(c -> marks.stream().noneMatch(c::sameAs))
                        .toList();
        marks.addAll(ofClass);
        out.add(bean(made, factory, names(m), marks));
    }

    /** The annotations of the class, and the qualifiers its superclasses hand to it. */
    private List<Mark> classMarks(FType t) {
        List<Mark> out = qualifiers.marks(t.markers, t);
        scope.ancestry(t).stream()
                .filter(up -> up != t && !up.isInterface)
                .flatMap(up -> qualifiers.marks(up.markers, up).stream())
                .filter(m -> qualifiers.qualifies(m) && Qualifiers.inherited(m))
                .filter(m -> t.markers.stream().noneMatch(own -> own.simple().equals(m.name())))
                .forEach(out::add);
        return out;
    }

    static BeanNames names(FType t) {
        BeanNames given = names(t.markers, SpringRules.BEAN_NAMERS);
        return given.open() || !given.known().isEmpty()
                ? given
                : new BeanNames(Set.of(Marker.quoted(t.beanName)), false);
    }

    static BeanNames names(FMethod m) {
        BeanNames given = names(m.markers, Set.of(SpringRules.BEAN));
        return given.open() || !given.known().isEmpty()
                ? given
                : new BeanNames(Set.of(Marker.quoted(m.name)), false);
    }

    /** The names that annotations of these kinds write. */
    private static BeanNames names(List<Marker> markers, Set<String> namers) {
        Set<String> names = new LinkedHashSet<>();
        for (Marker m : markers) {
            if (namers.contains(m.simple())) {
                names.addAll(m.values().getOrDefault("value", List.of()));
                names.addAll(m.values().getOrDefault("name", List.of()));
            }
        }
        names.remove(Marker.quoted(""));
        return new BeanNames(names, !names.stream().allMatch(Marker::isString));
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

    private Bean bean(FType type, @Nullable FType factory, BeanNames names, List<Mark> marks) {
        List<Mark> written = qualifiers.withMeta(marks);
        boolean optional = optional(written);
        for (FType t = factory == null ? type.outer : factory; t != null; t = t.outer) {
            optional |= optional(qualifiers.withMeta(qualifiers.marks(t.markers, t)));
        }
        boolean primary = written.stream().anyMatch(m -> m.is(Set.of(SpringRules.PRIMARY)));
        boolean ranked = written.stream().anyMatch(m -> m.is(SpringRules.RANKS));
        return new Bean(type, factory, names, marks, primary, optional, ranked);
    }

    private static boolean optional(List<Mark> marks) {
        return marks.stream()
                .anyMatch(m ->
                        "Profile".equals(m.name())
                                || m.name().startsWith("Conditional")
                                || m.is(Set.of(SpringRules.BEAN)) && noCandidate(m.written()));
    }

    /** Whether {@code @Bean} says that not every field of its type is given the bean. */
    private static boolean noCandidate(Marker bean) {
        return bean.values().containsKey("autowireCandidate")
                || bean.values().containsKey("defaultCandidate");
    }
}
