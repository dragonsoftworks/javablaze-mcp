package com.dragonsoftworks.javablaze.rules;

import com.dragonsoftworks.javablaze.rules.support.Literals;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.eclipse.jdt.internal.compiler.ast.AbstractMethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.Annotation;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.SingleMemberAnnotation;
import org.eclipse.jdt.internal.compiler.ast.TypeDeclaration;

import java.util.ArrayList;
import java.util.List;

/** Annotation members that alias a path attribute through {@code @AliasFor}. */
final class MetaAliases {
    private MetaAliases() {}

    static List<String> paths(TypeDeclaration td, Endpoint.Source s) {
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
                if ("AliasFor".equals(Names.annotationName(a)) && aliasesPath(a, member, s)) {
                    out.add(member);
                    break;
                }
            }
        }
        return out;
    }

    private static boolean aliasesPath(Annotation a, String member, Endpoint.Source s) {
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
