package com.dragonsoftworks.javablaze.rules.spring;

import com.dragonsoftworks.javablaze.model.Marker;
import com.dragonsoftworks.javablaze.rules.support.Literals;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.eclipse.jdt.internal.compiler.ast.Annotation;
import org.eclipse.jdt.internal.compiler.ast.ArrayInitializer;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.MemberValuePair;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/** The bean name a Spring class has, and the annotations that name or pick a bean. */
public final class BeanNames {

    private BeanNames() {}

    /** The explicit or default bean name of a stereotype on a class; null when it names none. */
    public static String beanName(Annotation[] anns, char[] src, String simple) {
        String written = SpringRules.writtenName(anns, SpringRules.BEAN_NAMERS, src);
        if (written != null) {
            return written;
        }
        if (!hasStereotype(anns)) {
            return null;
        }
        return defaultBeanName(simple);
    }

    /** The annotations as written, with the values of their members. */
    public static List<Marker> markers(
            Annotation[] anns, char[] src, UnaryOperator<String> consts) {
        if (anns == null) {
            return List.of();
        }
        List<Marker> out = new ArrayList<>();
        for (Annotation a : anns) {
            String path = Names.typePath(a.type);
            if (path != null) {
                Map<String, List<String>> values = new HashMap<>();
                for (MemberValuePair p : a.memberValuePairs()) {
                    if (p.value != null) {
                        values.put(new String(p.name), values(p.value, src, consts));
                    }
                }
                out.add(new Marker(path, values));
            }
        }
        return out;
    }

    /** The values that one written member value holds, each as {@link Marker} holds it. */
    public static List<String> values(Expression e, char[] src, UnaryOperator<String> consts) {
        if (e instanceof ArrayInitializer ai) {
            return ai.expressions == null
                    ? List.of()
                    : Arrays.stream(ai.expressions)
                            .flatMap(x -> values(x, src, consts).stream())
                            .toList();
        }
        String known = Literals.concat(e, consts, src);
        String text = new String(src, e.sourceStart, e.sourceEnd - e.sourceStart + 1);
        return List.of(known == null ? text : Marker.quoted(known));
    }

    private static boolean hasStereotype(Annotation[] anns) {
        return anns != null
                && Arrays.stream(anns)
                        .map(Names::annotationName)
                        .anyMatch(n -> n != null && SpringRules.BEAN_NAMERS.contains(n));
    }

    private static String defaultBeanName(String simple) {
        if (simple == null || simple.isEmpty()) {
            return null;
        }
        // Spring keeps a name that starts with two capitals: URLSender
        boolean capitals = simple.length() > 1 && Character.isUpperCase(simple.charAt(1));
        if (capitals && Character.isUpperCase(simple.charAt(0))) {
            return simple;
        }
        return Character.toLowerCase(simple.charAt(0)) + simple.substring(1);
    }
}
