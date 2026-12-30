package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.rules.support.Literals;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.eclipse.jdt.internal.compiler.ast.ASTNode;
import org.eclipse.jdt.internal.compiler.ast.AllocationExpression;
import org.eclipse.jdt.internal.compiler.ast.BinaryExpression;
import org.eclipse.jdt.internal.compiler.ast.Block;
import org.eclipse.jdt.internal.compiler.ast.CastExpression;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.FieldReference;
import org.eclipse.jdt.internal.compiler.ast.LambdaExpression;
import org.eclipse.jdt.internal.compiler.ast.MessageSend;
import org.eclipse.jdt.internal.compiler.ast.OperatorIds;
import org.eclipse.jdt.internal.compiler.ast.QualifiedNameReference;
import org.eclipse.jdt.internal.compiler.ast.ReturnStatement;
import org.eclipse.jdt.internal.compiler.ast.SingleNameReference;
import org.eclipse.jdt.internal.compiler.ast.ThisReference;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** A written string expression kept for reading test request paths and verbs. */
sealed interface ArgExpr {

    record Lit(String text) implements ArgExpr {}

    record Ref(String id) implements ArgExpr {}

    record Qual(List<String> ids) implements ArgExpr {}

    record Plus(ArgExpr left, ArgExpr right) implements ArgExpr {}

    record Call(@Nullable ArgExpr recv, String name, List<ArgExpr> args) implements ArgExpr {}

    record New(String type, List<ArgExpr> args) implements ArgExpr {}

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
        if (e instanceof LambdaExpression l) {
            return lambda(l, src);
        }
        if (e instanceof MessageSend ms) {
            return call(ms, src);
        }
        if (e instanceof AllocationExpression a) {
            return allocation(a, src);
        }
        return reference(e, src);
    }

    private static ArgExpr call(MessageSend ms, char[] src) {
        ArgExpr recv = null;
        if (ms.receiver != null && !(ms.receiver instanceof ThisReference)) {
            recv = of(ms.receiver, src);
        }
        return new Call(recv, new String(ms.selector), arguments(ms.arguments, src));
    }

    private static ArgExpr allocation(AllocationExpression a, char[] src) {
        String type = Names.typePath(a.type);
        return new New(type == null ? "" : type, arguments(a.arguments, src));
    }

    private static List<ArgExpr> arguments(Expression[] args, char[] src) {
        List<ArgExpr> out = new ArrayList<>();
        if (args != null) {
            for (Expression e : args) {
                out.add(of(e, src));
            }
        }
        return out;
    }

    private static ArgExpr lambda(LambdaExpression l, char[] src) {
        ArgExpr path = pathCall(l.body, src);
        return path != null ? path : new Unknown();
    }

    private static ArgExpr reference(Expression e, char[] src) {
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
                && (b.bits & ASTNode.OperatorMASK) >> ASTNode.OperatorSHIFT == OperatorIds.PLUS) {
            return new Plus(of(b.left, src), of(b.right, src));
        }
        return new Unknown();
    }

    /** The path a URI builder lambda writes with {@code path(...)}, else null. */
    private static ArgExpr pathCall(ASTNode node, char[] src) {
        if (node instanceof MessageSend ms) {
            return messagePath(ms, src);
        }
        if (node instanceof Block b) {
            return blockPath(b, src);
        }
        if (node instanceof ReturnStatement r) {
            return pathCall(r.expression, src);
        }
        return null;
    }

    private static ArgExpr messagePath(MessageSend ms, char[] src) {
        ArgExpr direct = pathArgument(ms, src);
        if (direct != null) {
            return direct;
        }
        ArgExpr inReceiver = pathCall(ms.receiver, src);
        if (inReceiver != null) {
            return inReceiver;
        }
        if (ms.arguments == null) {
            return null;
        }
        for (Expression arg : ms.arguments) {
            ArgExpr found = pathCall(arg, src);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static ArgExpr pathArgument(MessageSend ms, char[] src) {
        if (!"path".equals(new String(ms.selector))
                || ms.arguments == null
                || ms.arguments.length < 1) {
            return null;
        }
        ArgExpr value = of(ms.arguments[0], src);
        return value instanceof Unknown ? null : value;
    }

    private static ArgExpr blockPath(Block b, char[] src) {
        if (b.statements == null) {
            return null;
        }
        ASTNode[] statements = b.statements;
        for (ASTNode statement : statements) {
            ArgExpr found = pathCall(statement, src);
            if (found != null) {
                return found;
            }
        }
        return null;
    }
}
