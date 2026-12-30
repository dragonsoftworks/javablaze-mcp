package com.dragonsoftworks.javablaze.model;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Lexical context of a site: file, enclosing type and the enclosing method's locals. */
public final class Ctx {
    public final FFile file;
    public final FType type;
    public final FMethod method;
    public final Ctx enclosing;
    private final Map<String, List<Decl>> locals = new HashMap<>();

    /** A local or parameter and the source range where its name is in scope. */
    private record Decl(TExpr type, int from, int to) {}

    public Ctx(FFile file, FType type, FMethod method) {
        this(file, type, method, null);
    }

    public Ctx(FFile file, FType type, FMethod method, Ctx enclosing) {
        this.file = Objects.requireNonNull(file);
        this.type = type;
        this.method = method;
        this.enclosing = enclosing;
    }

    public void declare(String name, TExpr type, int from, int to) {
        locals.computeIfAbsent(name, k -> new ArrayList<>()).add(new Decl(type, from, to));
    }

    public boolean hasLocal(String name) {
        return locals.containsKey(name);
    }

    /**
     * The type of the latest declaration covering {@code pos}; null when none; Unknown when two of
     * the latest differ.
     */
    public TExpr localAt(String name, int pos) {
        Decl latest = null;
        TExpr found = null;
        for (Decl d : locals.getOrDefault(name, List.of())) {
            if (d.from <= pos && pos <= d.to) {
                if (latest == null || d.from > latest.from) {
                    latest = d;
                    found = d.type;
                } else if (d.from == latest.from && !latest.type.equals(d.type)) {
                    return new TExpr.Unknown();
                }
            }
        }
        return found;
    }
}
