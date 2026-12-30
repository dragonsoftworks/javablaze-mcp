package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Marker;
import com.dragonsoftworks.javablaze.rules.spring.SpringRules;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/** Whether the annotations of a bean are those a field asks for, as Spring compares them. */
final class Qualifiers {

    /** How sure it is, the least first. */
    enum Match {
        NO,
        MAYBE,
        YES;

        Match or(Match other) {
            return compareTo(other) < 0 ? other : this;
        }

        Match and(Match other) {
            return compareTo(other) < 0 ? this : other;
        }
    }

    /** A written annotation and its declaration, null when the project has none. */
    record Mark(Marker written, @Nullable FType type) {

        String name() {
            return written.simple();
        }

        boolean is(Set<String> library) {
            return type == null && library.contains(name());
        }

        /** Whether both are one annotation, their values aside. */
        boolean sameAs(Mark other) {
            return type == other.type && (type != null || name().equals(other.name()));
        }
    }

    /** The names of a bean; one that is written but not known makes them open. */
    record BeanNames(Set<String> known, boolean open) {

        Match match(String value) {
            boolean certain = Marker.isString(value) && !open;
            boolean has = known.contains(value);
            return has ? Match.YES : certain ? Match.NO : Match.MAYBE;
        }
    }

    private static final String VALUE = "value";
    private static final String EMPTY = Marker.quoted("");
    private static final Set<String> QUALIFIER = Set.of("Qualifier");
    private static final Set<String> LIBRARY = Set.of("Qualifier", "Named");

    /** Annotations that beans and fields both have and that tell none of them apart. */
    private static final Set<String> NO_QUALIFIERS =
            Set.of(
                    "Lazy",
                    "Order",
                    "Value",
                    "Valid",
                    "Getter",
                    "Setter",
                    "NonNull",
                    "Nullable",
                    "Generated",
                    "Deprecated",
                    "SuppressWarnings");

    // regex: the class a written name ends in, its .class cut
    private static final Pattern CLASS = Pattern.compile("\\.class$");

    private final TypeScope scope;

    Qualifiers(TypeScope scope) {
        this.scope = Objects.requireNonNull(scope);
    }

    /** The annotations with their declarations, as the type they stand in or on names them. */
    List<Mark> marks(List<Marker> written, FType at) {
        List<Mark> out = new ArrayList<>();
        for (Marker m : written) {
            List<FType> found = scope.named(m.path(), at.file, at);
            boolean one = found.size() == 1 && found.get(0).isAnnotation;
            out.add(new Mark(m, one ? found.get(0) : null));
        }
        return out;
    }

    /** The annotations and, behind each the project declares, those written on it. */
    List<Mark> withMeta(List<Mark> marks) {
        List<Mark> out = new ArrayList<>(marks);
        marks.forEach(m -> out.addAll(meta(m)));
        return out;
    }

    private List<Mark> meta(Mark m) {
        return m.type() == null ? List.of() : marks(m.type().markers, m.type());
    }

    private List<Mark> metaQualifiers(Mark m) {
        return meta(m).stream().filter(x -> x.is(QUALIFIER)).toList();
    }

    boolean qualifies(Mark m) {
        return m.is(LIBRARY) || !metaQualifiers(m).isEmpty();
    }

    /** Whether a superclass hands the annotation to the class. */
    static boolean inherited(Mark m) {
        return m.is(QUALIFIER) || m.type() != null && m.type().annotations.contains("Inherited");
    }

    /** Whether both have an annotation of a library that may be a qualifier. */
    static boolean shareUnknown(List<Mark> asked, List<Mark> given) {
        return asked.stream()
                .filter(a -> a.type() == null)
                .filter(a -> !a.is(LIBRARY) && !a.is(NO_QUALIFIERS))
                .filter(a -> !a.is(SpringRules.INJECTORS))
                .anyMatch(a -> given.stream().anyMatch(a::sameAs));
    }

    /** Whether a bean with these annotations and names has every qualifier that is asked for. */
    Match match(List<Mark> asked, List<Mark> given, BeanNames names) {
        Match all = Match.YES;
        for (Mark a : asked) {
            if (qualifies(a)) {
                all = all.and(match(a, given, names));
            }
        }
        return all;
    }

    private Match match(Mark asked, List<Mark> given, BeanNames names) {
        Match own = direct(asked, given, names);
        List<Mark> behind = metaQualifiers(asked);
        // @Qualifier("x") on the annotation asks for x itself; a bare one asks for the annotation
        if (own == Match.YES
                || behind.isEmpty()
                || behind.stream().anyMatch(q -> value(q).equals(List.of(EMPTY)))) {
            return own;
        }
        Match meta = Match.YES;
        for (Mark q : behind) {
            meta = meta.and(direct(q, given, names));
        }
        return own.or(meta);
    }

    /** By the same annotation with the same values, or by a name that is its only value. */
    private Match direct(Mark asked, List<Mark> given, BeanNames names) {
        Match found = Match.NO;
        for (Mark g : withMeta(given)) {
            if (g.sameAs(asked)) {
                found = found.or(sameValues(asked, g));
            }
        }
        Set<String> members = asked.written().values().keySet();
        List<String> value = value(asked);
        boolean named = Set.of(VALUE).equals(members) && value.size() == 1;
        return named ? found.or(names.match(value.get(0))) : found;
    }

    private static List<String> value(Mark m) {
        return m.written().values().getOrDefault(VALUE, List.of(EMPTY));
    }

    private static Match sameValues(Mark a, Mark b) {
        if (a.type() == null) {
            return sameValues(value(a), value(b), true);
        }
        Map<String, List<String>> of = a.written().values();
        Map<String, List<String>> other = b.written().values();
        Set<String> members = new LinkedHashSet<>(of.keySet());
        members.addAll(other.keySet());
        Match all = Match.YES;
        for (String member : members) {
            FMethod declared = member(a.type(), member);
            List<String> byDefault = declared == null ? null : declared.defaultValue;
            List<String> x = of.getOrDefault(member, byDefault);
            List<String> y = other.getOrDefault(member, byDefault);
            all =
                    all.and(
                            x == null || y == null
                                    ? Match.MAYBE
                                    : sameValues(x, y, mayBeConstant(declared)));
        }
        return all;
    }

    private static @Nullable FMethod member(FType annotation, String name) {
        for (FMethod m : annotation.methods) {
            if (m.name.equals(name) && m.ret != null) {
                return m;
            }
        }
        return null;
    }

    /** Whether the value of a member may be written by the name of a constant that holds it. */
    private static boolean mayBeConstant(@Nullable FMethod member) {
        if (member == null) {
            return true;
        }
        String type = member.ret.replace("[]", "");
        return "String".equals(type) || Primitives.is(type);
    }

    private static Match sameValues(List<String> a, List<String> b, boolean constants) {
        if (a.equals(b)) {
            return Match.YES;
        }
        if (a.size() != b.size()) {
            return Match.NO;
        }
        Match all = Match.YES;
        for (int i = 0; i < a.size(); i++) {
            all = all.and(sameValue(a.get(i), b.get(i), constants));
        }
        return all;
    }

    private static Match sameValue(String a, String b, boolean constants) {
        if (a.equals(b)) {
            return Match.YES;
        }
        if (Marker.isString(a) && Marker.isString(b)) {
            return Match.NO;
        }
        if (constants) {
            return Match.MAYBE;
        }
        // an enum constant or a class, with or without what is before its name
        return last(a).equals(last(b)) ? Match.YES : Match.NO;
    }

    private static String last(String written) {
        String name = CLASS.matcher(written).replaceAll("");
        return name.substring(name.lastIndexOf('.') + 1);
    }
}
