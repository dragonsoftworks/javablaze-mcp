package com.dragonsoftworks.javablaze.model;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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

    /** True for a type no source declares, such as a Lombok builder; its lines are not its own. */
    public boolean synthetic;

    /** The Lombok builder type synthesized for this class, when one was made. */
    public FType lombokBuilder;

    /** The {@code @Builder} setter prefix of this class, empty when none is written. */
    public String lombokSetterPrefix = "";

    /** The fields with {@code @Singular}, by the explicit singular name or empty when automatic. */
    public final Map<String, String> lombokSingular = new HashMap<>();

    /** Lombok methods generated in another type for a field of this type, such as a builder. */
    public final List<FMethod> lombokRelated = new ArrayList<>();

    public boolean isRecord;

    /** Declared inside a method body or an initializer, anonymous types included. */
    public boolean local;

    public final List<String> supers = new ArrayList<>();

    /** The supertypes as written, dotted when qualified, parallel to {@link #supers}. */
    public final List<String> superPaths = new ArrayList<>();

    /** The type arguments written on each supertype, parallel to {@link #supers}. */
    public final List<List<String>> superArgs = new ArrayList<>();

    /** The type parameters by name, each with its bounds as written, or null when none. */
    public final Map<String, List<String>> typeParams = new LinkedHashMap<>();

    /** Fields, enum constants and record components: the one source of the name-to-type view. */
    public final List<FMember> members = new ArrayList<>();

    /** Field name to its type as written; a field without a written type has none. */
    public final Map<String, String> writtenTypes = new HashMap<>();

    private final Map<String, FMember> memberByName = new HashMap<>();
    public final List<FMethod> methods = new ArrayList<>();
    public final Set<String> annotations = new LinkedHashSet<>();

    /** The line of each written annotation, by simple name and qualified written name. */
    public final Map<String, Integer> annotationLines = new HashMap<>();

    /** How the type is declared; null when not known, which counts as reachable. */
    public Access access;

    public boolean isInterface;
    public boolean isAbstract;
    public boolean isAnnotation;
    public boolean isEnum;

    /** True for a nested type that does not inherit its enclosing type's type parameters. */
    public boolean isStatic;

    /** The Spring bean name of the class, written or its decapitalized simple name; null. */
    public String beanName;

    /** The annotations written on the type, with their values. */
    public final List<Marker> markers = new ArrayList<>();

    /** The topics or queues of a class-level broker listener, name=value; null when none. */
    public String channel;

    /** Field name to what a bean may come from: its annotations, and parameters it is given. */
    public final Map<String, List<Wire>> wires = new HashMap<>();

    /** The literal prefix of a {@code @ConfigurationProperties} on the type, or null. */
    public String configPrefix;

    /** Fields bound to a config key, by {@code @Value} or by the type's prefix. */
    public final List<Bind> binds = new ArrayList<>();

    /** Field name to the name it binds from, where an annotation gives another. */
    public final Map<String, String> boundNames = new HashMap<>();

    /** The names of the static fields. */
    public final Set<String> statics = new HashSet<>();

    /** The names of the fields that are given a value where they are declared. */
    public final Set<String> initialized = new HashSet<>();

    /** Adds a member with its first and last source line, unless one of that name is there. */
    public void addMember(
            String name, String type, int line, List<String> args, int firstLine, int lastLine) {
        if (!memberByName.containsKey(name)) {
            FMember m = new FMember(name, type, line, args, firstLine, lastLine, new HashMap<>());
            memberByName.put(name, m);
            members.add(m);
        }
    }

    /** The member of that name declared here, or null. */
    public FMember member(String name) {
        return memberByName.get(name);
    }

    /** The Lombok methods of a field, on this type and the types directly inside it. */
    public List<FMethod> lombokMethods(String field) {
        List<FMethod> out = new ArrayList<>();
        collectLombok(out, methods, field);
        for (FType nested : file.types) {
            if (equals(nested.outer)) {
                collectLombok(out, nested.methods, field);
            }
        }
        for (FMethod m : lombokRelated) {
            if (field.equals(m.lombokField) && !out.contains(m)) {
                out.add(m);
            }
        }
        return out;
    }

    private static void collectLombok(List<FMethod> out, List<FMethod> methods, String field) {
        for (FMethod m : methods) {
            if (field.equals(m.lombokField)) {
                out.add(m);
            }
        }
    }

    /** The method of that name whose declaration or annotation is on that line, or null. */
    public FMethod methodAt(String name, int line) {
        for (FMethod m : methods) {
            if (m.name.equals(name) && (m.line == line || m.annotationLines.containsValue(line))) {
                return m;
            }
        }
        return null;
    }

    /** How many members the outline of the type lists. */
    public int memberCount() {
        return Math.toIntExact(
                        methods.stream().filter(m -> !m.implicit && !m.recordAccessor).count())
                + members.size();
    }

    /** The only abstract method of an interface; empty for a class or another number of them. */
    public Optional<FMethod> functionalMethod() {
        List<FMethod> abstracts = methods.stream().filter(m -> m.isAbstract).toList();
        return isInterface && abstracts.size() == 1
                ? Optional.of(abstracts.get(0))
                : Optional.empty();
    }

    public String display() {
        return outer == null ? simple : outer.display() + "." + simple;
    }

    /** The names of a record's components, in order; none for another type. */
    public List<String> components() {
        return isRecord
                ? members.stream().map(FMember::name).filter(n -> !statics.contains(n)).toList()
                : List.of();
    }
}
