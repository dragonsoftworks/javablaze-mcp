package com.dragonsoftworks.javablaze.model;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** One declared type. */
public final class FType {
    public String simple;
    public String fqn;
    public FFile file;
    public FType outer;
    public int line;
    public int firstLine;
    public int lastLine;
    public final List<String> supers = new ArrayList<>();
    public final Map<String, String> fields = new HashMap<>();
    public final List<FMethod> methods = new ArrayList<>();
    public final Set<String> annotations = new LinkedHashSet<>();
    public boolean isInterface;
    public boolean isAnnotation;

    /** The bean name written on the class ({@code @Service("x")}), or null. */
    public String beanName;

    /** Field name to the bean name its injection annotation writes. */
    public final Map<String, String> wires = new HashMap<>();

    /** The literal prefix of a {@code @ConfigurationProperties} on the type, or null. */
    public String configPrefix;

    /** Fields bound to a config key, by {@code @Value} or by the type's prefix. */
    public final List<Bind> binds = new ArrayList<>();

    public String display() {
        return outer == null ? simple : outer.display() + "." + simple;
    }
}
