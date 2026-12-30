package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Marker;
import com.dragonsoftworks.javablaze.model.Wire;
import com.dragonsoftworks.javablaze.rules.spring.SpringRules;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * What a field asks of Spring: the annotations on it and on the parameters that fill it, the bean
 * name that {@code @Resource} writes, if any, and the name of the field or of the one parameter
 * that fills it; null when it is open whether Spring does.
 */
record InjectionPoint(
        List<Marker> markers,
        @Nullable String resource,
        @Nullable String name,
        boolean nameFirst,
        boolean injected,
        boolean byLombok) {

    static InjectionPoint of(FType declaring, FMember field) {
        List<Wire> wires = declaring.wires.getOrDefault(field.name(), List.of());
        List<Marker> markers = new ArrayList<>();
        wires.forEach(w -> markers.addAll(w.markers()));
        boolean assigned = wires.stream().anyMatch(w -> w.by() != null);
        if (!assigned) {
            // a constructor that does more than assign the parameter of the field's name
            for (FMethod m : declaring.methods) {
                if ("<init>".equals(m.name)) {
                    markers.addAll(m.paramMarkers.getOrDefault(field.name(), List.of()));
                }
            }
        }
        boolean asks =
                field.annotationLines().keySet().stream().anyMatch(SpringRules.INJECTORS::contains);
        boolean left = declaring.beanName != null && !declaring.initialized.contains(field.name());
        return new InjectionPoint(
                markers,
                resource(markers),
                asks ? field.name() : name(declaring, field, wires),
                field.annotationLines().containsKey("Resource"),
                asks || assigned || left,
                !asks && !assigned && lombok(declaring));
    }

    private static @Nullable String name(FType declaring, FMember field, List<Wire> wires) {
        List<Wire> given = wires.stream().filter(w -> w.by() != null).toList();
        List<Wire> asking = given.stream().filter(w -> autowired(w.by())).toList();
        if (!asking.isEmpty()) {
            return onlyName(asking);
        }
        long constructors = declaring.methods.stream().filter(m -> "<init>".equals(m.name)).count();
        if (declaring.beanName == null || constructors != 1) {
            return null;
        }
        if (!given.isEmpty()) {
            return onlyName(given);
        }
        return copied(declaring, field) ? field.name() : null;
    }

    private static boolean autowired(@Nullable FMethod by) {
        // @Resource on a setter asks for the name of the property
        return by != null
                && by.annotations.stream()
                        .anyMatch(a -> SpringRules.INJECTORS.contains(a) && !"Resource".equals(a));
    }

    private static @Nullable String onlyName(List<Wire> wires) {
        List<String> names = wires.stream().map(Wire::name).distinct().toList();
        return names.size() == 1 ? names.get(0) : null;
    }

    /** Whether the constructor of a record, or the one Lombok writes, takes the field. */
    private static boolean copied(FType declaring, FMember field) {
        String type = Names.simple(field.type());
        return (declaring.isRecord || lombok(declaring))
                && !declaring.initialized.contains(field.name())
                && !declaring.statics.contains(field.name())
                && declaring.methods.stream()
                        .anyMatch(m -> "<init>".equals(m.name) && m.params.contains(type));
    }

    private static @Nullable String resource(List<Marker> markers) {
        for (Marker m : markers) {
            List<String> names = m.values().getOrDefault("name", List.of());
            if ("Resource".equals(m.simple()) && !names.isEmpty()) {
                return names.get(0);
            }
        }
        return null;
    }

    /** Whether Lombok writes a constructor that takes fields. */
    private static boolean lombok(FType t) {
        return !t.isRecord
                && t.methods.stream()
                        .anyMatch(
                                m -> m.implicit && "<init>".equals(m.name) && !m.params.isEmpty());
    }
}
