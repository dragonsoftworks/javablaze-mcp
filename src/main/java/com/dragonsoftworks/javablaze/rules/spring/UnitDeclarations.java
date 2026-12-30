package com.dragonsoftworks.javablaze.rules.spring;

import org.eclipse.jdt.internal.compiler.ASTVisitor;
import org.eclipse.jdt.internal.compiler.ast.AbstractMethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.Annotation;
import org.eclipse.jdt.internal.compiler.ast.Argument;
import org.eclipse.jdt.internal.compiler.ast.CompilationUnitDeclaration;
import org.eclipse.jdt.internal.compiler.ast.FieldDeclaration;
import org.eclipse.jdt.internal.compiler.ast.MarkerAnnotation;
import org.eclipse.jdt.internal.compiler.ast.NormalAnnotation;
import org.eclipse.jdt.internal.compiler.ast.SingleMemberAnnotation;
import org.eclipse.jdt.internal.compiler.ast.TypeDeclaration;
import org.eclipse.jdt.internal.compiler.ast.TypeReference;
import org.eclipse.jdt.internal.compiler.lookup.BlockScope;
import org.eclipse.jdt.internal.compiler.lookup.ClassScope;
import org.eclipse.jdt.internal.compiler.lookup.CompilationUnitScope;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** The types of a unit by position and its annotations by position. */
final class UnitDeclarations extends ASTVisitor {
    final List<TypeDeclaration> types = new ArrayList<>();
    final List<Annotation> anns = new ArrayList<>();

    private boolean type(TypeDeclaration td) {
        types.add(td);
        return true;
    }

    private boolean annotation(Annotation a) {
        anns.add(a);
        return true;
    }

    @Override
    public boolean visit(TypeDeclaration td, CompilationUnitScope s) {
        return type(td);
    }

    @Override
    public boolean visit(TypeDeclaration td, ClassScope s) {
        return type(td);
    }

    @Override
    public boolean visit(TypeDeclaration td, BlockScope s) {
        return type(td);
    }

    @Override
    public boolean visit(MarkerAnnotation a, BlockScope s) {
        return annotation(a);
    }

    @Override
    public boolean visit(MarkerAnnotation a, ClassScope s) {
        return annotation(a);
    }

    @Override
    public boolean visit(NormalAnnotation a, BlockScope s) {
        return annotation(a);
    }

    @Override
    public boolean visit(NormalAnnotation a, ClassScope s) {
        return annotation(a);
    }

    @Override
    public boolean visit(SingleMemberAnnotation a, BlockScope s) {
        return annotation(a);
    }

    @Override
    public boolean visit(SingleMemberAnnotation a, ClassScope s) {
        return annotation(a);
    }

    static UnitDeclarations of(CompilationUnitDeclaration cu) {
        UnitDeclarations v = new UnitDeclarations();
        // a unit with a recovered syntax error skips its whole traverse: walk each type instead
        if (cu.types != null) {
            for (TypeDeclaration td : cu.types) {
                td.traverse(v, cu.scope);
            }
        }
        v.types.sort(Comparator.comparingInt(t -> t.declarationSourceStart));
        addHiddenAnnotations(v);
        v.anns.sort(Comparator.comparingInt(a -> a.sourceStart));
        return v;
    }

    /** The parser hangs a declaration annotation before a primitive type on the type: missed. */
    private static void addHiddenAnnotations(UnitDeclarations v) {
        Set<Annotation> known = Collections.newSetFromMap(new IdentityHashMap<>());
        known.addAll(v.anns);
        for (TypeDeclaration td : v.types) {
            addFieldAnnotations(td, known, v.anns);
            addArgumentAnnotations(td, known, v.anns);
        }
    }

    private static void addFieldAnnotations(
            TypeDeclaration td, Set<Annotation> known, List<Annotation> anns) {
        if (td.fields == null) {
            return;
        }
        for (FieldDeclaration f : td.fields) {
            addTypeAnnotations(f.annotations, f.type, known, anns);
        }
    }

    private static void addArgumentAnnotations(
            TypeDeclaration td, Set<Annotation> known, List<Annotation> anns) {
        if (td.methods == null) {
            return;
        }
        for (AbstractMethodDeclaration md : td.methods) {
            for (Argument a : md.arguments == null ? new Argument[0] : md.arguments) {
                addTypeAnnotations(a.annotations, a.type, known, anns);
            }
        }
    }

    private static void addTypeAnnotations(
            Annotation[] own, TypeReference type, Set<Annotation> known, List<Annotation> anns) {
        addNew(own, known, anns);
        if (type == null || type.annotations == null) {
            return;
        }
        for (Annotation[] level : type.annotations) {
            addNew(level, known, anns);
        }
    }

    private static void addNew(Annotation[] found, Set<Annotation> known, List<Annotation> anns) {
        if (found == null) {
            return;
        }
        for (Annotation a : found) {
            if (known.add(a)) {
                anns.add(a);
            }
        }
    }
}
