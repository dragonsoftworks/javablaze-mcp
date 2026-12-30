package com.dragonsoftworks.javablaze.rules.spring;

import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.rules.Endpoint;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.eclipse.jdt.internal.compiler.ast.AbstractMethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.Annotation;
import org.eclipse.jdt.internal.compiler.ast.TypeDeclaration;

import java.util.List;
import java.util.Map;
import java.util.function.IntUnaryOperator;

/** Project meta-annotations that compose Spring endpoint annotations. */
final class SpringMeta {
    private static final SpringRules.TypeFacts NONE =
            new SpringRules.TypeFacts(Map.of(), null, List.of(), List.of(), null);

    private SpringMeta() {}

    /** The endpoint source of a type, resolving project meta-annotations through the context. */
    static Endpoint.Source source(
            TypeDeclaration td,
            FFile file,
            char[] src,
            String path,
            IntUnaryOperator line,
            SpringConstants consts,
            Map<String, SpringRules.TypeFacts> ctx) {
        return new Endpoint.Source(
                file,
                name -> consts.resolve(td, name),
                src,
                path,
                line,
                name -> metaOf(name, td, consts, ctx));
    }

    private static Endpoint.Meta metaOf(
            String name,
            TypeDeclaration td,
            SpringConstants consts,
            Map<String, SpringRules.TypeFacts> ctx) {
        String fqn = consts.qualifyType(td, name);
        if (fqn == null) {
            return null;
        }
        return ctx.getOrDefault(fqn, NONE).meta();
    }

    /** Records the annotation types a file names, so a meta-annotation triggers a reread. */
    static void collectRefs(
            List<TypeDeclaration> types, SpringConstants consts, SpringRules.Result out) {
        for (TypeDeclaration td : types) {
            refs(td, td.annotations, consts, out);
            if (td.methods != null) {
                for (AbstractMethodDeclaration md : td.methods) {
                    refs(td, md.annotations, consts, out);
                }
            }
        }
    }

    private static void refs(
            TypeDeclaration td, Annotation[] anns, SpringConstants consts, SpringRules.Result out) {
        if (anns == null) {
            return;
        }
        for (Annotation a : anns) {
            String written = Names.typePath(a.type);
            if (written == null) {
                continue;
            }
            String fqn = consts.qualifyType(td, written);
            if (fqn != null) {
                out.metaRefs.add(fqn);
            }
        }
    }

    /** Whether one of the named annotations is a project meta-annotation with endpoint meaning. */
    static boolean needsReread(SpringRules.Result r, Map<String, SpringRules.TypeFacts> ctx) {
        for (String ref : r.metaRefs) {
            SpringRules.TypeFacts facts = ctx.get(ref);
            if (facts != null && facts.meta() != null) {
                return true;
            }
        }
        return false;
    }
}
