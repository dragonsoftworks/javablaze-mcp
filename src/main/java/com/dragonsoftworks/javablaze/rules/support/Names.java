package com.dragonsoftworks.javablaze.rules.support;

import org.eclipse.jdt.internal.compiler.ast.Annotation;
import org.eclipse.jdt.internal.compiler.ast.ParameterizedQualifiedTypeReference;
import org.eclipse.jdt.internal.compiler.ast.ParameterizedSingleTypeReference;
import org.eclipse.jdt.internal.compiler.ast.TypeParameter;
import org.eclipse.jdt.internal.compiler.ast.TypeReference;
import org.eclipse.jdt.internal.compiler.ast.Wildcard;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Names read off compiler AST nodes. */
public final class Names {

    private Names() {}

    /** The part after the last dot, or the whole name when it has none. */
    public static String simple(String dotted) {
        return dotted.substring(dotted.lastIndexOf('.') + 1);
    }

    /** The simple name of a type reference, or null when it has none (a union type). */
    public static String typeName(TypeReference tr) {
        if (tr == null) {
            return null;
        }
        char[] last = tr.getLastToken();
        return last == null ? null : new String(last);
    }

    /** Type parameters by name, each with all its bounds as written, or null when none. */
    public static Map<String, List<String>> typeParams(TypeParameter[] params) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        if (params != null) {
            for (TypeParameter p : params) {
                List<String> bounds = bounds(p);
                out.put(new String(p.name), bounds.isEmpty() ? null : bounds);
            }
        }
        return out;
    }

    private static List<String> bounds(TypeParameter p) {
        List<String> bounds = new ArrayList<>();
        addBound(bounds, p.type);
        if (p.bounds != null) {
            for (TypeReference bound : p.bounds) {
                addBound(bounds, bound);
            }
        }
        return bounds;
    }

    private static void addBound(List<String> into, TypeReference tr) {
        String path = typePath(tr);
        if (path != null) {
            into.add(path);
        }
    }

    /** A type reference as written, dotted when qualified, without type arguments; null if none. */
    public static String typePath(TypeReference tr) {
        if (tr == null || tr.getTypeName() == null) {
            return null;
        }
        List<String> parts = new ArrayList<>();
        for (char[] c : tr.getTypeName()) {
            parts.add(new String(c));
        }
        return String.join(".", parts);
    }

    /**
     * The simple name with every dimension, varargs written as {@code ...}; null when the type has
     * no name.
     */
    public static String dimensionedName(TypeReference tr, boolean varargs) {
        String name = typeName(tr);
        if (name == null) {
            return null;
        }
        int dims = tr.dimensions() - (varargs ? 1 : 0);
        return name + "[]".repeat(dims) + (varargs ? "..." : "");
    }

    /** A written type without type arguments: its path, with {@code []} behind it for an array. */
    public static String written(TypeReference tr) {
        String path = typePath(tr);
        return path == null || tr.dimensions() == 0 ? path : path + "[]".repeat(tr.dimensions());
    }

    /** A written type with its type arguments, theirs included. */
    public static String writtenInFull(TypeReference t) {
        String head = t == null ? null : typePath(t);
        List<String> inner = typeArgs(t);
        if (head == null || inner.isEmpty()) {
            return head == null ? null : written(t);
        }
        return inner.stream()
                .map(i -> i == null ? "?" : i)
                .collect(Collectors.joining(",", head + "<", ">" + "[]".repeat(t.dimensions())));
    }

    /**
     * A type reference's type arguments as written, one per argument, their own arguments included;
     * null for an unbounded wildcard. Empty when it has none or a diamond.
     */
    public static List<String> typeArgs(TypeReference tr) {
        List<String> out = new ArrayList<>();
        if (tr instanceof ParameterizedSingleTypeReference p) {
            addTypeArgs(out, p.typeArguments);
        } else if (tr instanceof ParameterizedQualifiedTypeReference q && q.typeArguments != null) {
            for (TypeReference[] segment : q.typeArguments) {
                addTypeArgs(out, segment);
            }
        }
        return out;
    }

    private static void addTypeArgs(List<String> out, TypeReference[] args) {
        if (args == null) {
            return;
        }
        for (TypeReference a : args) {
            out.add(writtenInFull(a instanceof Wildcard w ? w.bound : a));
        }
    }

    /** The words of a space-separated list, as a set. */
    public static Set<String> words(String spaced) {
        return Set.of(spaced.split(" "));
    }

    /** The simple name of an annotation; a package-qualified one is still its last name. */
    public static String annotationName(Annotation a) {
        return typeName(a.type);
    }

    /** The simple names of the annotations, in order; empty when there are none. */
    public static List<String> annotationNames(Annotation[] anns) {
        List<String> out = new ArrayList<>();
        if (anns != null) {
            for (Annotation a : anns) {
                out.add(annotationName(a));
            }
        }
        return out;
    }
}
