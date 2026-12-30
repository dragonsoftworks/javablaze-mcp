package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.TExpr.Gives;

import org.eclipse.jdt.internal.compiler.ASTVisitor;
import org.eclipse.jdt.internal.compiler.ast.ASTNode;
import org.eclipse.jdt.internal.compiler.ast.AllocationExpression;
import org.eclipse.jdt.internal.compiler.ast.Assignment;
import org.eclipse.jdt.internal.compiler.ast.Block;
import org.eclipse.jdt.internal.compiler.ast.ForStatement;
import org.eclipse.jdt.internal.compiler.ast.LambdaExpression;
import org.eclipse.jdt.internal.compiler.ast.MessageSend;
import org.eclipse.jdt.internal.compiler.ast.ReturnStatement;
import org.eclipse.jdt.internal.compiler.ast.Statement;
import org.eclipse.jdt.internal.compiler.ast.ThrowStatement;
import org.eclipse.jdt.internal.compiler.ast.TrueLiteral;
import org.eclipse.jdt.internal.compiler.ast.TypeDeclaration;
import org.eclipse.jdt.internal.compiler.ast.WhileStatement;
import org.eclipse.jdt.internal.compiler.lookup.BlockScope;

/** Whether a lambda may stand where a value is wanted, and where none is, by its written body. */
final class LambdaBody {

    private LambdaBody() {}

    static Gives gives(LambdaExpression l) {
        if (!(l.body instanceof Block block)) {
            // an assignment covers a += b and a++ too
            return l.body instanceof MessageSend
                            || l.body instanceof AllocationExpression
                            || l.body instanceof Assignment
                    ? Gives.EITHER
                    : Gives.VALUE;
        }
        if (returnsValue(block)) {
            return Gives.VALUE;
        }
        return neverEnds(block) ? Gives.EITHER : Gives.NOTHING;
    }

    private static boolean returnsValue(Block block) {
        Returns returns = new Returns();
        block.traverse(returns, null);
        return returns.value;
    }

    /** Looks for a return of the block itself, no lambda or class in it, that has a value. */
    private static final class Returns extends ASTVisitor {
        private boolean value;

        @Override
        public boolean visit(ReturnStatement r, BlockScope s) {
            value |= r.expression != null;
            return false;
        }

        @Override
        public boolean visit(LambdaExpression inner, BlockScope s) {
            return false;
        }

        @Override
        public boolean visit(TypeDeclaration inner, BlockScope s) {
            return false;
        }
    }

    /** Whether the block ends in a throw or an endless loop. */
    private static boolean neverEnds(Block block) {
        Statement[] in = block.statements;
        ASTNode last = in == null || in.length == 0 ? null : in[in.length - 1];
        return last instanceof ThrowStatement
                || last instanceof WhileStatement w && w.condition instanceof TrueLiteral
                || last instanceof ForStatement f && f.condition == null;
    }
}
