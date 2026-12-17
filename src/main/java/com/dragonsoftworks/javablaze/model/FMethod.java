package com.dragonsoftworks.javablaze.model;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** One declared method or constructor. */
public final class FMethod {
    public FType owner;
    public String name;
    public final List<String> params = new ArrayList<>();
    public String ret;
    public boolean varargs;
    public boolean isStatic;
    public boolean recordAccessor;
    public int line;
    public final Set<String> annotations = new LinkedHashSet<>();

    /** The line of each written annotation, by simple name. */
    public final Map<String, Integer> annotationLines = new HashMap<>();

    /** The line of the named annotation, else the method line. */
    public int annotationLine(String simple) {
        return annotationLines.getOrDefault(simple, line);
    }

    /** The event classes a listener annotation names ({@code @EventListener(X.class)}). */
    public final List<String> listens = new ArrayList<>();

    /** The {@code @Scheduled} timing as written ({@code cron=...}), null if not literal or none. */
    public String schedule;

    /** For a method without parameters that only returns {@code f("lit")}: [f, lit]. */
    public String[] mount;

    public Ctx ctx;

    public String display() {
        return owner.display() + "." + name + "(" + String.join(",", params) + ")";
    }

    public boolean arityFits(int argc) {
        if (argc < 0) {
            return true;
        }
        return varargs ? argc >= params.size() - 1 : argc == params.size();
    }
}
