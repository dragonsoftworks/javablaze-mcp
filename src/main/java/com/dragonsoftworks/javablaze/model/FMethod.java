package com.dragonsoftworks.javablaze.model;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** One declared method or constructor. */
public final class FMethod {
    public FType owner;
    public String name;
    public final List<String> params = new ArrayList<>();
    public String ret;
    public boolean varargs;
    public boolean isStatic;
    public boolean isPrivate;
    public boolean lombok;
    public boolean recordAccessor;
    public int line;
    public final Set<String> annotations = new LinkedHashSet<>();

    /** The event classes a listener annotation names ({@code @EventListener(X.class)}). */
    public final List<String> listens = new ArrayList<>();

    /** The {@code @Scheduled} timing as written ({@code cron=...}), "unknown" if not literal; null if none. */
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
