package com.dragonsoftworks.javablaze.rules.spring;

import com.dragonsoftworks.javablaze.model.Corpus;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.TypeUse;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Listeners that run on an event type by name: those of a supertype, and those of a catch-all event
 * class that forward a marker annotation the event carries.
 */
public final class SpringListeners {

    /** A listener of a catch-all class counts only when it names a marker of the event. */
    private static final Set<String> CATCH_ALL =
            Set.of("ApplicationEvent", "EventObject", "Object");

    /** One listener that reaches the event, the line of its listener annotation and why. */
    public record Listener(FMethod method, int line, String how) {}

    private final Corpus index;

    public SpringListeners(Corpus index) {
        this.index = index;
    }

    /** The listeners of a supertype of the event, not the ones that name the event itself. */
    public List<Listener> of(FType event) {
        Set<String> supers = supertypes(event);
        List<Listener> out = new ArrayList<>();
        for (FFile f : index.files()) {
            for (FType t : f.types) {
                for (FMethod m : t.methods) {
                    String how = reason(event, supers, t, m);
                    if (how != null) {
                        out.add(new Listener(m, listenerLine(m), how));
                    }
                }
            }
        }
        return out;
    }

    /** The line of the method's listener annotation, else the method line. */
    private static int listenerLine(FMethod m) {
        for (String a : m.annotations) {
            if (SpringRules.LISTENERS.contains(a)) {
                return m.annotationLine(a);
            }
        }
        return m.line;
    }

    private String reason(FType event, Set<String> supers, FType owner, FMethod m) {
        for (String heard : heard(owner, m)) {
            if (supers.contains(heard) && !CATCH_ALL.contains(heard)) {
                return "by name; listens to supertype " + heard;
            }
            if (CATCH_ALL.contains(heard)) {
                String marker = forwarded(event, m);
                if (marker != null) {
                    return "by name; listens to " + heard + ", forwards @" + marker;
                }
            }
        }
        return null;
    }

    /** The event classes a listener method hears: the annotation's, else its first parameter's. */
    private static List<String> heard(FType owner, FMethod m) {
        boolean annotated = m.annotations.stream().anyMatch(SpringRules.LISTENERS::contains);
        boolean interfaceListener =
                "onApplicationEvent".equals(m.name) && owner.supers.contains("ApplicationListener");
        if (!annotated && !interfaceListener) {
            return List.of();
        }
        if (!m.listens.isEmpty()) {
            return m.listens;
        }
        return m.params.isEmpty() ? List.of() : List.of(m.params.get(0));
    }

    /** A marker annotation of the event that the listener's body names, or null. */
    private String forwarded(FType event, FMethod m) {
        for (String marker : event.annotations) {
            for (TypeUse u : index.typeUses(marker)) {
                if (u.ctx().method == m) {
                    return marker;
                }
            }
        }
        return null;
    }

    /** The names of every supertype of the type, by simple name, through source types. */
    private Set<String> supertypes(FType event) {
        Set<String> names = new LinkedHashSet<>();
        List<FType> level = List.of(event);
        while (!level.isEmpty()) {
            List<FType> next = new ArrayList<>();
            for (FType t : level) {
                for (String s : t.supers) {
                    if (s != null && names.add(s)) {
                        next.addAll(index.types(s));
                    }
                }
            }
            level = next;
        }
        return names;
    }
}
