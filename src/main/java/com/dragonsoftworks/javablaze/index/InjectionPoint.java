package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Marker;
import com.dragonsoftworks.javablaze.model.Wire;
import com.dragonsoftworks.javablaze.rules.spring.SpringRules;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * What a field asks of Spring: the annotations on it and on the parameters that fill it, and the
 * bean name that {@code @Resource} writes, if any.
 */
record InjectionPoint(
        List<Marker> markers, @Nullable String resource, boolean injected, boolean byLombok) {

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
                asks || assigned || left,
                !asks && !assigned && lombok(declaring));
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
