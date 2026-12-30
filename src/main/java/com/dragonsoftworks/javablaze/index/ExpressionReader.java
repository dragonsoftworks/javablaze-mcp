package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.model.TExpr.Applied;
import com.dragonsoftworks.javablaze.model.TExpr.Array;
import com.dragonsoftworks.javablaze.model.TExpr.Binary;
import com.dragonsoftworks.javablaze.model.TExpr.CallOf;
import com.dragonsoftworks.javablaze.model.TExpr.Choice;
import com.dragonsoftworks.javablaze.model.TExpr.Diamond;
import com.dragonsoftworks.javablaze.model.TExpr.Element;
import com.dragonsoftworks.javablaze.model.TExpr.FieldOf;
import com.dragonsoftworks.javablaze.model.TExpr.Function;
import com.dragonsoftworks.javablaze.model.TExpr.Implicit;
import com.dragonsoftworks.javablaze.model.TExpr.Name;
import com.dragonsoftworks.javablaze.model.TExpr.Named;
import com.dragonsoftworks.javablaze.model.TExpr.Nested;
import com.dragonsoftworks.javablaze.model.TExpr.QName;
import com.dragonsoftworks.javablaze.model.TExpr.Super;
import com.dragonsoftworks.javablaze.model.TExpr.This;
import com.dragonsoftworks.javablaze.model.TExpr.Unary;
import com.dragonsoftworks.javablaze.model.TExpr.Unknown;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.eclipse.jdt.internal.compiler.ast.ASTNode;
import org.eclipse.jdt.internal.compiler.ast.AllocationExpression;
import org.eclipse.jdt.internal.compiler.ast.Argument;
import org.eclipse.jdt.internal.compiler.ast.ArrayAllocationExpression;
import org.eclipse.jdt.internal.compiler.ast.ArrayReference;
import org.eclipse.jdt.internal.compiler.ast.BinaryExpression;
import org.eclipse.jdt.internal.compiler.ast.Block;
import org.eclipse.jdt.internal.compiler.ast.CastExpression;
import org.eclipse.jdt.internal.compiler.ast.CharLiteral;
import org.eclipse.jdt.internal.compiler.ast.ClassLiteralAccess;
import org.eclipse.jdt.internal.compiler.ast.ConditionalExpression;
import org.eclipse.jdt.internal.compiler.ast.DoubleLiteral;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.FalseLiteral;
import org.eclipse.jdt.internal.compiler.ast.FieldReference;
import org.eclipse.jdt.internal.compiler.ast.FloatLiteral;
import org.eclipse.jdt.internal.compiler.ast.IfStatement;
import org.eclipse.jdt.internal.compiler.ast.InstanceOfExpression;
import org.eclipse.jdt.internal.compiler.ast.IntLiteral;
import org.eclipse.jdt.internal.compiler.ast.LambdaExpression;
import org.eclipse.jdt.internal.compiler.ast.LongLiteral;
import org.eclipse.jdt.internal.compiler.ast.MessageSend;
import org.eclipse.jdt.internal.compiler.ast.NameReference;
import org.eclipse.jdt.internal.compiler.ast.NullLiteral;
import org.eclipse.jdt.internal.compiler.ast.OperatorIds;
import org.eclipse.jdt.internal.compiler.ast.QualifiedAllocationExpression;
import org.eclipse.jdt.internal.compiler.ast.QualifiedNameReference;
import org.eclipse.jdt.internal.compiler.ast.QualifiedSuperReference;
import org.eclipse.jdt.internal.compiler.ast.QualifiedThisReference;
import org.eclipse.jdt.internal.compiler.ast.ReferenceExpression;
import org.eclipse.jdt.internal.compiler.ast.ReturnStatement;
import org.eclipse.jdt.internal.compiler.ast.SingleNameReference;
import org.eclipse.jdt.internal.compiler.ast.Statement;
import org.eclipse.jdt.internal.compiler.ast.StringLiteral;
import org.eclipse.jdt.internal.compiler.ast.SuperReference;
import org.eclipse.jdt.internal.compiler.ast.SwitchExpression;
import org.eclipse.jdt.internal.compiler.ast.ThisReference;
import org.eclipse.jdt.internal.compiler.ast.TrueLiteral;
import org.eclipse.jdt.internal.compiler.ast.TypeReference;
import org.eclipse.jdt.internal.compiler.ast.UnaryExpression;
import org.eclipse.jdt.internal.compiler.ast.YieldStatement;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Turns the compiler's expressions into the model's, one call site per written call. */
final class ExpressionReader {
    private final Cursor cursor;
    private final Map<MessageSend, Site> calls = new IdentityHashMap<>();
    private final Map<AllocationExpression, Site> allocations = new IdentityHashMap<>();
    private final Map<ReferenceExpression, Site> references = new IdentityHashMap<>();

    ExpressionReader(Cursor cursor) {
        this.cursor = Objects.requireNonNull(cursor);
    }

    Site site(MessageSend ms) {
        return calls.computeIfAbsent(ms, k -> new Site());
    }

    Site site(AllocationExpression a) {
        return allocations.computeIfAbsent(a, k -> new Site());
    }

    Site site(ReferenceExpression re) {
        return references.computeIfAbsent(re, k -> new Site());
    }

    TExpr read(Expression e) {
        if (e == null) {
            return new Unknown();
        }
        TExpr shaped = shaped(e);
        if (shaped == null) {
            shaped = compound(e);
        }
        if (shaped != null) {
            return shaped;
        }
        TExpr ref = reference(e);
        return ref != null ? ref : typed(e);
    }

    /** An expression with children, calls and lambdas; null when {@code e} is none. */
    private TExpr shaped(Expression e) {
        if (e instanceof MessageSend ms) {
            return new CallOf(site(ms));
        }
        if (e instanceof ArrayReference ar) {
            return new Element(read(ar.receiver));
        }
        if (e instanceof FieldReference f) {
            return new FieldOf(read(f.receiver), new String(f.token));
        }
        if (e instanceof ReferenceExpression r) {
            return new Function(
                    r.isConstructorReference() ? constructed(r.lhs) : new CallOf(site(r)),
                    null,
                    TExpr.Gives.EITHER);
        }
        if (e instanceof LambdaExpression l) {
            return function(l);
        }
        return null;
    }

    /** A choice, switch, allocation, unary, binary or comparison; null when {@code e} is none. */
    private TExpr compound(Expression e) {
        if (e instanceof ConditionalExpression c) {
            return new Choice(List.of(read(c.valueIfTrue), read(c.valueIfFalse)), true);
        }
        if (e instanceof SwitchExpression s) {
            List<TExpr> arms = new ArrayList<>();
            collectResults(s.statements, arms);
            return arms.isEmpty() ? new Unknown() : new Choice(List.copyOf(arms), false);
        }
        if (e instanceof QualifiedAllocationExpression q) {
            if (q.enclosingInstance != null) {
                return new Nested(
                        read(q.enclosingInstance), Names.typePath(q.type), Names.typeArgs(q.type));
            }
            if (q.anonymousType != null) {
                return new Named("<anon@" + cursor.line(q.anonymousType.sourceStart) + ">");
            }
        }
        if (e instanceof AllocationExpression a && diamond(a)) {
            return new Diamond(site(a));
        }
        if (e instanceof UnaryExpression u) {
            return unary(u);
        }
        if (e instanceof BinaryExpression b) {
            return binary(b);
        }
        if (e instanceof InstanceOfExpression) {
            return new Named("boolean");
        }
        return null;
    }

    private TExpr unary(UnaryExpression u) {
        String op = operator(u.bits);
        if (op == null) {
            return new Unknown();
        }
        return "!".equals(op) ? new Named("boolean") : new Unary(op, read(u.expression));
    }

    private TExpr binary(BinaryExpression b) {
        String op = operator(b.bits);
        if (op == null) {
            return new Unknown();
        }
        if (booleanResult(op)) {
            return new Named("boolean");
        }
        return new Binary(op, read(b.left), read(b.right));
    }

    private static boolean booleanResult(String op) {
        return switch (op) {
            case "&&", "||", "==", "!=", "<", "<=", ">", ">=" -> true;
            default -> false;
        };
    }

    /** The operator of a unary or binary expression, as written; null when it is none. */
    private static String operator(int bits) {
        int op = (bits & ASTNode.OperatorMASK) >> ASTNode.OperatorSHIFT;
        return switch (op) {
            case OperatorIds.PLUS -> "+";
            case OperatorIds.MINUS -> "-";
            case OperatorIds.MULTIPLY -> "*";
            case OperatorIds.DIVIDE -> "/";
            case OperatorIds.REMAINDER -> "%";
            case OperatorIds.TWIDDLE -> "~";
            case OperatorIds.NOT -> "!";
            case OperatorIds.AND -> "&";
            case OperatorIds.OR -> "|";
            case OperatorIds.XOR -> "^";
            case OperatorIds.AND_AND -> "&&";
            case OperatorIds.OR_OR -> "||";
            case OperatorIds.LEFT_SHIFT -> "<<";
            case OperatorIds.RIGHT_SHIFT -> ">>";
            case OperatorIds.UNSIGNED_RIGHT_SHIFT -> ">>>";
            case OperatorIds.LESS -> "<";
            case OperatorIds.LESS_EQUAL -> "<=";
            case OperatorIds.GREATER -> ">";
            case OperatorIds.GREATER_EQUAL -> ">=";
            case OperatorIds.EQUAL_EQUAL -> "==";
            case OperatorIds.NOT_EQUAL -> "!=";
            case OperatorIds.EQUAL -> "=";
            case OperatorIds.PLUS_PLUS -> "++";
            case OperatorIds.MINUS_MINUS -> "--";
            default -> null;
        };
    }

    /** Whether {@code new T<>(..)} leaves its type arguments to be told. */
    static boolean diamond(AllocationExpression a) {
        return a.type != null && (a.type.bits & ASTNode.IsDiamond) != 0;
    }

    /** What {@code Type::new} builds: the parser reads a bare type there as a name. */
    private static TExpr constructed(Expression type) {
        return switch (type) {
            case TypeReference t -> declaredOrArray(t);
            case NameReference n -> new Named(n.toString());
            default -> new Unknown();
        };
    }

    private TExpr function(LambdaExpression l) {
        List<TExpr> params = new ArrayList<>();
        if (l.arguments != null) {
            for (Argument a : l.arguments) {
                params.add(a.type == null ? new Unknown() : declaredOrArray(a.type));
            }
        }
        Expression body = result(l);
        TExpr back = body == null && endsWithoutValue(l) ? new Named("void") : read(body);
        return new Function(back, params, LambdaBody.gives(l));
    }

    /** The result expressions of a switch block's yields, blocks and ifs included. */
    private void collectResults(Statement[] statements, List<TExpr> out) {
        if (statements == null) {
            return;
        }
        for (ASTNode statement : statements) {
            collectResult(statement, out);
        }
    }

    private void collectResult(ASTNode statement, List<TExpr> out) {
        if (statement instanceof YieldStatement y) {
            if (y.expression != null) {
                out.add(read(y.expression));
            }
        } else if (statement instanceof Block b) {
            collectResults(b.statements, out);
        } else if (statement instanceof IfStatement i) {
            collectBranch(i.thenStatement, out);
            collectBranch(i.elseStatement, out);
        }
    }

    private void collectBranch(ASTNode branch, List<TExpr> out) {
        if (branch != null) {
            collectResult(branch, out);
        }
    }

    /** What a lambda gives back: its expression, or that of the one return that ends its block. */
    private static Expression result(LambdaExpression l) {
        if (l.body instanceof Expression e) {
            return e;
        }
        Statement[] in = l.body instanceof Block b ? b.statements : null;
        return in != null && in.length > 0 && in[in.length - 1] instanceof ReturnStatement r
                ? r.expression
                : null;
    }

    /**
     * Whether the last statement of a lambda's block is a call or the like, after which it ends.
     */
    private static boolean endsWithoutValue(LambdaExpression l) {
        Statement[] in = l.body instanceof Block b ? b.statements : null;
        return in == null
                || in.length == 0
                || in[in.length - 1] instanceof Expression
                || in[in.length - 1] instanceof ReturnStatement;
    }

    /** A this, super or name; null when {@code e} is none of them. */
    private static TExpr reference(Expression e) {
        if (e instanceof SuperReference) {
            return new Super(null);
        }
        // a QualifiedSuperReference is a ThisReference to the compiler
        if (e instanceof QualifiedSuperReference q) {
            return new Super(Names.typePath(q.qualification));
        }
        if (e instanceof QualifiedThisReference q) {
            return new This(Names.typePath(q.qualification));
        }
        if (e instanceof ThisReference tr) {
            return tr.isImplicitThis() ? new Implicit() : new This(null);
        }
        if (e instanceof SingleNameReference n) {
            return new Name(new String(n.token), n.sourceStart);
        }
        if (e instanceof QualifiedNameReference q) {
            String constant = Primitives.constant(q.toString());
            if (constant != null) {
                return new Named(constant);
            }
            List<String> ids = new ArrayList<>();
            for (char[] t : q.tokens) {
                ids.add(new String(t));
            }
            return new QName(ids, q.sourceStart);
        }
        return null;
    }

    /** The type an expression builds or is written as, else unknown. */
    private static TExpr typed(Expression e) {
        if (e instanceof AllocationExpression a && a.type != null) {
            return declaredOrArray(a.type);
        }
        if (e instanceof ArrayAllocationExpression a) {
            TExpr out = declared(a.type);
            for (int i = 0; i < a.dimensions.length; i++) {
                out = new Array(out);
            }
            return out;
        }
        if (e instanceof CastExpression c && c.type != null) {
            return declaredOrArray(c.type);
        }
        if (e instanceof ClassLiteralAccess c) {
            return new Applied("Class", Collections.singletonList(Names.written(c.type)));
        }
        TExpr literal = literal(e);
        return literal != null ? literal : new Unknown();
    }

    /** A literal expression's type, or null when {@code e} is no literal. */
    private static TExpr literal(Expression e) {
        if (e instanceof StringLiteral) {
            return new Named("String");
        }
        if (e instanceof IntLiteral i) {
            i.computeConstant();
            return new TExpr.IntConst(i.constant == null ? 0 : i.constant.longValue());
        }
        if (e instanceof LongLiteral) {
            return new Named("long");
        }
        if (e instanceof FloatLiteral) {
            return new Named("float");
        }
        if (e instanceof DoubleLiteral) {
            return new Named("double");
        }
        if (e instanceof CharLiteral) {
            return new Named("char");
        }
        if (e instanceof TrueLiteral || e instanceof FalseLiteral) {
            return new Named("boolean");
        }
        if (e instanceof NullLiteral) {
            return new TExpr.Null();
        }
        return null;
    }

    /** A written type; an array type wraps the element type once per dimension. */
    static TExpr declaredOrArray(TypeReference tr) {
        TExpr out = declared(tr);
        for (int i = 0; i < tr.dimensions(); i++) {
            out = new Array(out);
        }
        return out;
    }

    /** A written type, with its type arguments when it has any. */
    static TExpr declared(TypeReference tr) {
        List<String> args = Names.typeArgs(tr);
        String name = Names.typePath(tr);
        return args.isEmpty() ? new Named(name) : new Applied(name, args);
    }
}
