package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.rules.support.Literals;

import org.eclipse.jdt.internal.compiler.ast.BinaryExpression;
import org.eclipse.jdt.internal.compiler.ast.CastExpression;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.FieldReference;
import org.eclipse.jdt.internal.compiler.ast.OperatorIds;
import org.eclipse.jdt.internal.compiler.ast.QualifiedNameReference;
import org.eclipse.jdt.internal.compiler.ast.SingleNameReference;
import org.eclipse.jdt.internal.compiler.ast.ThisReference;

import java.util.ArrayList;
import java.util.List;

/** A written string expression kept for reading test request paths and verbs. */
sealed interface ArgExpr {

    record Lit(String text) implements ArgExpr {}

    record Ref(String id) implements ArgExpr {}

    record Qual(List<String> ids) implements ArgExpr {}

    record Plus(ArgExpr left, ArgExpr right) implements ArgExpr {}

    record Unknown() implements ArgExpr {}

    static ArgExpr of(Expression e, char[] src) {
        if (e == null) {
            return new Unknown();
        }
        if (e instanceof CastExpression c) {
            return of(c.expression, src);
        }
        String literal = Literals.literal(e, src);
        if (literal != null) {
            return new Lit(literal);
        }
        if (e instanceof SingleNameReference n) {
            return new Ref(new String(n.token));
        }
        if (e instanceof QualifiedNameReference q) {
            List<String> ids = new ArrayList<>();
            for (char[] t : q.tokens) {
                ids.add(new String(t));
            }
            return new Qual(ids);
        }
        if (e instanceof FieldReference f && f.receiver instanceof ThisReference) {
            return new Ref(new String(f.token));
        }
        if (e instanceof BinaryExpression b
                && (b.bits & org.eclipse.jdt.internal.compiler.ast.ASTNode.OperatorMASK)
                                >> org.eclipse.jdt.internal.compiler.ast.ASTNode.OperatorSHIFT
                        == OperatorIds.PLUS) {
            return new Plus(of(b.left, src), of(b.right, src));
        }
        return new Unknown();
    }
}
