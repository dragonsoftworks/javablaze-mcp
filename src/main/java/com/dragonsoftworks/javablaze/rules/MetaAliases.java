package com.dragonsoftworks.javablaze.rules;

import com.dragonsoftworks.javablaze.rules.support.Literals;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.eclipse.jdt.internal.compiler.ast.AbstractMethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.Annotation;
import org.eclipse.jdt.internal.compiler.ast.ClassLiteralAccess;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.NormalAnnotation;
import org.eclipse.jdt.internal.compiler.ast.SingleMemberAnnotation;
import org.eclipse.jdt.internal.compiler.ast.TypeDeclaration;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;

/** Annotation members that alias a path attribute through {@code @AliasFor}. */
final class MetaAliases {
    private MetaAliases() {}

    /** The paths a use of the annotation writes into an aliasing member, else the fallback. */
    static List<String> paths(
            Annotation use, List<String> members, List<String> fallback, Endpoint.Source s) {
        return writes(use, members) ? Endpoint.paths(use, members, s) : fallback;
    }

    private static boolean writes(Annotation use, List<String> members) {
        if (use instanceof SingleMemberAnnotation) {
            return members.contains("value");
        }
        return use instanceof NormalAnnotation na
                && na.memberValuePairs != null
                && Arrays.stream(na.memberValuePairs)
                        .anyMatch(p -> members.contains(new String(p.name)));
    }

    static List<String> members(TypeDeclaration td, Endpoint.Source s, Predicate<String> mapping) {
        List<String> out = new ArrayList<>();
        if (td.methods == null) {
            return out;
        }
        for (AbstractMethodDeclaration md : td.methods) {
            if (md.annotations == null) {
                continue;
            }
            String member = new String(md.selector);
            for (Annotation a : md.annotations) {
                if ("AliasFor".equals(Names.annotationName(a))
                        && aliasesPath(a, member, s, mapping)) {
                    out.add(member);
                    break;
                }
            }
        }
        return out;
    }

    private static boolean aliasesPath(
            Annotation a, String member, Endpoint.Source s, Predicate<String> mapping) {
        if (Endpoint.argument(a, "annotation") instanceof ClassLiteralAccess c
                && !mapping.test(Names.typeName(c.type))) {
            return false;
        }
        Expression target = Endpoint.argument(a, "attribute");
        if (target == null && a instanceof SingleMemberAnnotation sm) {
            target = sm.memberValue;
        }
        if (target != null) {
            String attr = Literals.concat(target, s.consts(), s.src());
            return "value".equals(attr) || "path".equals(attr);
        }
        return "value".equals(member) || "path".equals(member);
    }
}
