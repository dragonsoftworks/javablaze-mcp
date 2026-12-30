package com.dragonsoftworks.javablaze.rules.spring;

import com.dragonsoftworks.javablaze.model.Corpus;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.TypeUse;
import com.dragonsoftworks.javablaze.rules.support.Names;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Listeners that run on an event type by name: those of a supertype, and those of a catch-all event
 * class that forward a marker annotation the event carries.
 */
public final class SpringListeners {

    /** The Spring interface whose subtypes are event listeners. */
    private static final String APPLICATION_LISTENER = "ApplicationListener";

    /** A listener of a catch-all class counts only when it names a marker of the event. */
    private static final Set<String> CATCH_ALL =
            Set.of("ApplicationEvent", "EventObject", "Object");

    /** One listener that reaches the event, the line of its listener annotation and why. */
    public record Listener(FMethod method, int line, String how) {}

    /** A type that reaches {@code ApplicationListener}: its callback method, or the type itself. */
    public record TypeListener(FType type, FMethod method, int line) {

        /** The listener kind shown in an entry row. */
        public String kind() {
            return APPLICATION_LISTENER;
        }

        /** The owner and callback shown in the row. */
        public String who() {
            return method == null ? type.display() : method.display();
        }

        /** The unique tail of the entry key. */
        public String keyTail() {
            return method == null ? type.display() : method.name;
        }
    }

    /** The listener rows a type declares: its {@code onApplicationEvent} methods, else its line. */
    public List<TypeListener> types(FType type) {
        if (!reachesApplicationListener(type, new HashSet<>())) {
            return List.of();
        }
        List<TypeListener> out = new ArrayList<>();
        for (FMethod m : type.methods) {
            if ("onApplicationEvent".equals(m.name)) {
                out.add(new TypeListener(type, m, m.line));
            }
        }
        if (out.isEmpty()) {
            out.add(new TypeListener(type, null, type.line));
        }
        return out;
    }

    /**
     * Whether the type is, extends or implements {@code ApplicationListener} through project types.
     */
    private boolean reachesApplicationListener(FType type, Set<FType> seen) {
        if (!seen.add(type)) {
            return false;
        }
        for (String s : type.supers) {
            String simple = Names.simple(s);
            if (APPLICATION_LISTENER.equals(simple)) {
                return true;
            }
            for (FType up : index.types(simple)) {
                if (visibleFrom(type.file, up) && reachesApplicationListener(up, seen)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether a same-named type can be the one the file means: its import, package or wildcard. */
    private static boolean visibleFrom(FFile from, FType up) {
        String imported = from.single.get(up.simple);
        if (imported != null) {
            return imported.equals(up.fqn);
        }
        return from.pkg.equals(up.file.pkg) || from.demand.contains(up.file.pkg);
    }

    private final Corpus index;

    public SpringListeners(Corpus index) {
        this.index = Objects.requireNonNull(index);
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
    private List<String> heard(FType owner, FMethod m) {
        boolean annotated = m.annotations.stream().anyMatch(SpringRules.LISTENERS::contains);
        boolean interfaceListener =
                "onApplicationEvent".equals(m.name)
                        && reachesApplicationListener(owner, new HashSet<>());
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
