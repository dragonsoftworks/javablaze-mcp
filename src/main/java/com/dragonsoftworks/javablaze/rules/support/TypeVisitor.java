package com.dragonsoftworks.javablaze.rules.support;

import org.eclipse.jdt.internal.compiler.ASTVisitor;
import org.eclipse.jdt.internal.compiler.ast.TypeDeclaration;
import org.eclipse.jdt.internal.compiler.lookup.BlockScope;
import org.eclipse.jdt.internal.compiler.lookup.ClassScope;
import org.eclipse.jdt.internal.compiler.lookup.CompilationUnitScope;

/** A walk that treats top-level, member and local types alike. */
public abstract class TypeVisitor extends ASTVisitor {

    /** Called on entering a type; false skips its body. */
    protected abstract boolean enterType(TypeDeclaration td);

    protected abstract void exitType();

    @Override
    public boolean visit(TypeDeclaration td, CompilationUnitScope s) {
        return enterType(td);
    }

    @Override
    public void endVisit(TypeDeclaration td, CompilationUnitScope s) {
        exitType();
    }

    @Override
    public boolean visit(TypeDeclaration td, ClassScope s) {
        return enterType(td);
    }

    @Override
    public void endVisit(TypeDeclaration td, ClassScope s) {
        exitType();
    }

    @Override
    public boolean visit(TypeDeclaration td, BlockScope s) {
        return enterType(td);
    }

    @Override
    public void endVisit(TypeDeclaration td, BlockScope s) {
        exitType();
    }
}
