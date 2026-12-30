package com.dragonsoftworks.javablaze.rules.spring;

import com.dragonsoftworks.javablaze.rules.support.Literals;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.eclipse.jdt.internal.compiler.ast.Annotation;
import org.eclipse.jdt.internal.compiler.ast.MemberValuePair;
import org.eclipse.jdt.internal.compiler.ast.NormalAnnotation;
import org.eclipse.jdt.internal.compiler.ast.SingleMemberAnnotation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;

/** The bean names a Spring class, {@code @Bean} method or annotation carries. */
public final class BeanNames {

    private static final Set<String> QUALIFIERS = Set.of("Qualifier");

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

    /** All names the class's stereotype, explicit names and qualifiers give its bean. */
    public static List<String> classBeanNames(
            Annotation[] anns, char[] src, UnaryOperator<String> consts, String simple) {
        Set<String> out = new LinkedHashSet<>();
        List<String> explicit = writtenNames(anns, SpringRules.BEAN_NAMERS, src, consts);
        if (explicit.isEmpty()) {
            addDefaultBeanName(anns, simple, out);
        } else {
            out.addAll(explicit);
        }
        out.addAll(writtenNames(anns, QUALIFIERS, src, consts));
        return new ArrayList<>(out);
    }

    private static void addDefaultBeanName(Annotation[] anns, String simple, Set<String> out) {
        if (!hasStereotype(anns)) {
            return;
        }
        String name = defaultBeanName(simple);
        if (name != null) {
            out.add(name);
        }
    }

    /** All names a {@code @Bean} method declares, else its method name, and its qualifiers. */
    public static List<String> methodBeanNames(
            Annotation[] anns, char[] src, UnaryOperator<String> consts, String methodName) {
        Set<String> out = new LinkedHashSet<>();
        List<String> explicit = writtenNames(anns, SpringRules.BEAN_METHODS, src, consts);
        if (explicit.isEmpty()) {
            out.add(methodName);
        }
        out.addAll(explicit);
        out.addAll(writtenNames(anns, QUALIFIERS, src, consts));
        return new ArrayList<>(out);
    }

    /** The names an annotation of the catalog carries in its value or name member. */
    public static List<String> writtenNames(
            Annotation[] anns, Set<String> catalog, char[] src, UnaryOperator<String> consts) {
        List<String> out = new ArrayList<>();
        if (anns == null) {
            return out;
        }
        for (Annotation a : anns) {
            String name = Names.annotationName(a);
            if (name != null && catalog.contains(name)) {
                addNames(a, src, consts, out);
            }
        }
        return out;
    }

    private static void addNames(
            Annotation a, char[] src, UnaryOperator<String> consts, List<String> out) {
        if (a instanceof SingleMemberAnnotation sm) {
            Literals.strings(sm.memberValue, consts, src, out);
            return;
        }
        if (!(a instanceof NormalAnnotation na) || na.memberValuePairs == null) {
            return;
        }
        for (MemberValuePair p : na.memberValuePairs) {
            String name = new String(p.name);
            if ("value".equals(name) || "name".equals(name)) {
                Literals.strings(p.value, consts, src, out);
            }
        }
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
