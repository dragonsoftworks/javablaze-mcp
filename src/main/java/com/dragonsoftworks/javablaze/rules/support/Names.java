package com.dragonsoftworks.javablaze.rules.support;

import org.eclipse.jdt.internal.compiler.ast.Annotation;
import org.eclipse.jdt.internal.compiler.ast.TypeReference;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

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
