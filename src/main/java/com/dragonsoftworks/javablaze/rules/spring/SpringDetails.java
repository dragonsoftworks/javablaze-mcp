package com.dragonsoftworks.javablaze.rules.spring;

import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.eclipse.jdt.internal.compiler.ast.AbstractMethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.Annotation;
import org.eclipse.jdt.internal.compiler.ast.MemberValuePair;
import org.eclipse.jdt.internal.compiler.ast.NormalAnnotation;
import org.eclipse.jdt.internal.compiler.ast.TypeDeclaration;

import java.util.List;
import java.util.function.IntUnaryOperator;

/** Listener and schedule annotation details, resolved with the file's project constants. */
final class SpringDetails {
    private SpringDetails() {}

    static void apply(
            SpringRules.Result out,
            List<TypeDeclaration> types,
            char[] src,
            IntUnaryOperator line,
            SpringConstants consts) {
        for (TypeDeclaration td : types) {
            if (td.name != null && td.name.length > 0) {
                type(out, td, src, line, consts);
            }
        }
    }

    private static void type(
            SpringRules.Result out,
            TypeDeclaration td,
            char[] src,
            IntUnaryOperator line,
            SpringConstants consts) {
        String owner = SpringRules.ownerName(td);
        String channel = SpringRules.channel(td.annotations, src, name -> consts.resolve(td, name));
        if (channel != null) {
            out.channels.put(owner, channel);
        } else if (channelPending(td.annotations)) {
            out.detailRef = true;
        }
        if (td.methods == null) {
            return;
        }
        for (AbstractMethodDeclaration md : td.methods) {
            method(out, owner, td, md, src, line, consts);
        }
    }

    private static void method(
            SpringRules.Result out,
            String owner,
            TypeDeclaration td,
            AbstractMethodDeclaration md,
            char[] src,
            IntUnaryOperator line,
            SpringConstants consts) {
        List<FMethod.Run> runs =
                SpringRules.runs(md.annotations, src, name -> consts.resolve(td, name), line);
        if (runs.isEmpty()) {
            return;
        }
        int at = line.applyAsInt(md.sourceStart);
        out.runs.put(SpringRules.detailKey(owner, new String(md.selector), at), runs);
        if (runs.stream().anyMatch(r -> "Scheduled".equals(r.name()) && r.timing() == null)) {
            out.detailRef = true;
        }
    }

    private static boolean channelPending(Annotation[] anns) {
        if (anns == null) {
            return false;
        }
        for (Annotation a : anns) {
            if (!SpringRules.HANDLERS.containsValue(Names.annotationName(a))
                    || !(a instanceof NormalAnnotation na)) {
                continue;
            }
            if (hasChannelAttr(na)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasChannelAttr(NormalAnnotation na) {
        for (MemberValuePair p :
                na.memberValuePairs == null ? new MemberValuePair[0] : na.memberValuePairs) {
            if (SpringRules.CHANNEL_ATTRS.contains(new String(p.name))) {
                return true;
            }
        }
        return false;
    }
}
