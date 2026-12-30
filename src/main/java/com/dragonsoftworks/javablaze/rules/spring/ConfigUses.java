package com.dragonsoftworks.javablaze.rules.spring;

import com.dragonsoftworks.javablaze.rules.support.AnnotationText;
import com.dragonsoftworks.javablaze.rules.support.Literals;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.eclipse.jdt.internal.compiler.ast.Annotation;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.MemberValuePair;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;

/** The config keys an annotation reads. */
public final class ConfigUses {
    private ConfigUses() {}

    /**
     * The key of every {@code ${key}} or {@code ${key:default}} in any string of the annotation,
     * nested defaults too, and the name/value/prefix of {@code @ConditionalOnProperty}. A {@code
     * message} is left out: there {@code ${..}} is an expression of bean validation.
     */
    public static List<String> keys(Annotation a, char[] src, UnaryOperator<String> consts) {
        Set<String> out = new LinkedHashSet<>();
        AnnotationText.strings(
                a,
                consts,
                (annotation, attribute, text, at) -> {
                    if (!"message".equals(attribute)) {
                        out.addAll(placeholders(text));
                    }
                });
        if ("ConditionalOnProperty".equals(Names.annotationName(a))) {
            conditional(a, src, consts, out);
        }
        return List.copyOf(out);
    }

    /** The keys of the placeholders a string holds. */
    public static List<String> placeholders(String raw) {
        List<String> out = new ArrayList<>();
        for (int open = raw.indexOf("${"); open >= 0; open = raw.indexOf("${", open + 2)) {
            int end = open + 2;
            while (end < raw.length() && ":}".indexOf(raw.charAt(end)) < 0) {
                end++;
            }
            if (end == raw.length()) {
                continue;
            }
            String key = raw.substring(open + 2, end).trim();
            // a key that is itself built from a placeholder is unknown; the inner one is found
            if (!key.isEmpty() && key.indexOf('$') < 0 && key.indexOf('{') < 0) {
                out.add(key);
            }
        }
        return out;
    }

    private static void conditional(
            Annotation a, char[] src, UnaryOperator<String> consts, Set<String> out) {
        List<String> names = new ArrayList<>();
        String prefix = "";
        for (MemberValuePair p : a.memberValuePairs()) {
            String attribute = new String(p.name);
            if ("prefix".equals(attribute)) {
                prefix = dotted(p.value, src, consts);
            } else if ("name".equals(attribute) || "value".equals(attribute)) {
                Literals.strings(p.value, consts, src, names);
            }
        }
        for (String name : names) {
            if (!name.isBlank()) {
                out.add(prefix + name.trim());
            }
        }
    }

    private static String dotted(Expression e, char[] src, UnaryOperator<String> consts) {
        List<String> v = new ArrayList<>();
        Literals.strings(e, consts, src, v);
        return v.isEmpty() || v.get(0).isBlank() ? "" : v.get(0) + ".";
    }
}
