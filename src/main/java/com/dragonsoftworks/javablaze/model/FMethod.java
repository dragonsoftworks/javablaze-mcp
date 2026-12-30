package com.dragonsoftworks.javablaze.model;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/** One declared method or constructor. */
public final class FMethod {
    public FType owner;
    public String name;
    public final List<String> params = new ArrayList<>();

    /** The parameter names as declared, parallel to {@link #params}. */
    public final List<String> paramNames = new ArrayList<>();

    /** The parameter types as written, dotted when qualified; empty for a generated method. */
    public final List<String> paramPaths = new ArrayList<>();

    public String ret;

    /** How the method is declared; null when not known, which counts as reachable. */
    public Access access;

    /** The return type as written, type arguments included; null when none is written. */
    public String writtenReturn;

    /** The parameter types with their type arguments, parallel to {@link #params}. */
    public final List<String> writtenParams = new ArrayList<>();

    /** The type arguments written on each parameter type, parallel to {@link #params}. */
    public final List<List<String>> paramArgs = new ArrayList<>();

    /** The type arguments of one parameter type; none for a generated parameter without them. */
    public List<String> argsOf(int param) {
        return param < paramArgs.size() ? paramArgs.get(param) : List.of();
    }

    /** The annotations of one parameter by simple name; none for a generated parameter. */
    public Map<String, Integer> annotationsOf(int param) {
        return param < paramAnnotations.size() ? paramAnnotations.get(param) : Map.of();
    }

    /** One parameter type as written, dotted when qualified, less what varargs adds to it. */
    public String pathOf(int param) {
        if (param >= paramPaths.size() || paramPaths.get(param) == null) {
            return params.get(param);
        }
        String path = paramPaths.get(param);
        return varargs && param == params.size() - 1 ? path.substring(0, path.length() - 2) : path;
    }

    /** The parameter that takes an argument, the last for all that varargs takes; -1 for none. */
    public int paramOf(int arg) {
        return arg < params.size() ? arg : varargs ? params.size() - 1 : -1;
    }

    /** The type arguments written on the return type (null = unbounded wildcard). */
    public List<String> retArgs = List.of();

    /** The method's own type parameters by name, each with its bounds as written, or null. */
    public final Map<String, List<String>> typeParams = new LinkedHashMap<>();

    public boolean varargs;
    public boolean isStatic;

    /** Written without a body; a generated member has one. */
    public boolean isAbstract;

    /** Declared final, so no subtype overrides it. */
    public boolean isFinal;

    public boolean recordAccessor;

    /** The field a Lombok-generated getter, setter or builder method stands for; else null. */
    public String lombokField;

    /** On a constructor with {@code @Builder}: the generated {@code build()} that calls it. */
    public FMethod builtBy;

    /**
     * The value an annotation member declares after {@code default}, as {@link Marker} holds
     * values; null when it declares none.
     */
    public List<String> defaultValue;

    public int line;

    /** The first and last source line of the declaration; 0 for a generated member. */
    public int firstLine;

    public int lastLine;

    /** True for an implicit default or record canonical constructor. */
    public boolean implicit;

    public final Set<String> annotations = new LinkedHashSet<>();

    /** The line of each written annotation, by simple name and qualified written name. */
    public final Map<String, Integer> annotationLines = new HashMap<>();

    /** The annotations written on each parameter, by the same names as #annotationLines. */
    public final List<Map<String, Integer>> paramAnnotations = new ArrayList<>();

    /** The annotations of each annotated parameter with their values, by parameter name. */
    public final Map<String, List<Marker>> paramMarkers = new HashMap<>();

    /** The annotations with their values. */
    public final List<Marker> markers = new ArrayList<>();

    /** What the body of a {@code @Bean} method returns, and where; empty for other methods. */
    public final List<Returned> returned = new ArrayList<>();

    /** One returned expression. */
    public record Returned(TExpr value, Ctx ctx) {}

    /** The property mappings a mapper annotation on the method names. */
    public final List<FieldMapping> mappings = new ArrayList<>();

    /** The qualifier {@code @IterableMapping} picks the element's method by, or null. */
    public String elementQualifier;

    /** The qualifiers {@code @MapMapping} picks the key's and the value's method by, or null. */
    public String keyQualifier;

    public String valueQualifier;

    /** The method named by {@code @InheritInverseConfiguration}, or null when absent. */
    public String inheritInverse;

    /** The method named by {@code @InheritConfiguration}, or null when absent. */
    public String inheritForward;

    /** The line of the named annotation, else the method line. */
    public int annotationLine(String simple) {
        return annotationLines.getOrDefault(simple, line);
    }

    /** The literal of a method's {@code @Value} annotation, else null. */
    public String valueLiteral;

    /** The literal prefix of a {@code @Bean} method's {@code @ConfigurationProperties}, or null. */
    public String configPrefix;

    /** The event classes a listener annotation names ({@code @EventListener(X.class)}). */
    public final List<String> listens = new ArrayList<>();

    /**
     * Each written listener or background annotation, in order, repeats and {@code @Schedules}
     * members included.
     */
    public final List<Run> runs = new ArrayList<>();

    /** One such annotation: its simple name, line, and {@code @Scheduled} timing or null. */
    public record Run(String name, int line, String timing) {}

    /** For a method without parameters that only returns {@code f("lit")}: [f, lit]. */
    public String[] mount;

    public Ctx ctx;

    /** The targets, and the generated methods whose calls are calls of one of them. */
    public static List<FMethod> withBuilds(List<FMethod> targets) {
        return Stream.concat(
                        targets.stream(),
                        targets.stream().map(m -> m.builtBy).filter(Objects::nonNull))
                .toList();
    }

    /**
     * True when the method is written in source, not generated for a record, field or implicitly.
     */
    public boolean written() {
        return !implicit && !recordAccessor && lombokField == null;
    }

    /** A parameter type with a varargs marker written as its array type. */
    public static String signatureParam(String param) {
        String replaced = param;
        if (replaced != null) {
            replaced = replaced.replace("...", "[]");
        }
        return replaced;
    }

    /** The parameters under signature identity: an array and its varargs form are the same. */
    public static String signatureOf(List<String> params) {
        return String.join(",", params.stream().map(FMethod::signatureParam).toList());
    }

    /** Whether two parameter lists are the same signature. */
    public static boolean sameParams(List<String> a, List<String> b) {
        return signatureOf(a).equals(signatureOf(b));
    }

    /** The signature identity of a method, its type variables told apart by their bounds. */
    public static String signatureOf(FMethod m) {
        StringBuilder out = new StringBuilder(signatureOf(m.params));
        for (String param : m.params) {
            if (!m.declaresTypeVar(param)) {
                continue;
            }
            String name = param.replace("...", "").replace("[]", "");
            out.append('|').append(name).append(':').append(String.join("&", boundsOf(m, name)));
        }
        return out.toString();
    }

    /** Whether two methods have the same parameter signature, bounds of type variables included. */
    public static boolean sameParams(FMethod a, FMethod b) {
        return signatureOf(a).equals(signatureOf(b));
    }

    private static List<String> boundsOf(FMethod m, String name) {
        if (m.typeParams.containsKey(name)) {
            return simple(m.typeParams.get(name));
        }
        for (FType t = m.owner; t != null; t = t.outer) {
            if (t.typeParams.containsKey(name)) {
                return simple(t.typeParams.get(name));
            }
        }
        return List.of("Object");
    }

    private static List<String> simple(List<String> bounds) {
        if (bounds == null || bounds.isEmpty()) {
            return List.of("Object");
        }
        return bounds.stream().map(b -> b.substring(b.lastIndexOf('.') + 1)).toList();
    }

    /** True when the written name is a type parameter of this method or of a type around it. */
    public boolean declaresTypeVar(String written) {
        String name =
                Optional.ofNullable(written)
                        .map(w -> w.replace("...", "").replace("[]", ""))
                        .orElse("");
        if (typeParams.containsKey(name)) {
            return true;
        }
        for (FType t = owner; t != null; t = t.outer) {
            if (t.typeParams.containsKey(name)) {
                return true;
            }
        }
        return false;
    }

    /**
     * True when either method can override the other: same name, matching parameters, neither
     * static, neither private, package-private only in the same package, not a constructor. A type
     * variable on either side matches any type.
     */
    public boolean overrides(FMethod other) {
        if (!name.equals(other.name)
                || "<init>".equals(name)
                || isStatic
                || other.isStatic
                || access == Access.PRIVATE
                || other.access == Access.PRIVATE
                || params.size() != other.params.size()) {
            return false;
        }
        if ((access == Access.PACKAGE || other.access == Access.PACKAGE)
                && !packageOf(this).equals(packageOf(other))) {
            return false;
        }
        for (int i = 0; i < params.size(); i++) {
            String x = signatureParam(params.get(i));
            String y = signatureParam(other.params.get(i));
            if (!Objects.equals(x, y) && !declaresTypeVar(x) && !other.declaresTypeVar(y)) {
                return false;
            }
        }
        return true;
    }

    private static String packageOf(FMethod m) {
        return m.owner != null && m.owner.file != null ? m.owner.file.pkg : "";
    }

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
