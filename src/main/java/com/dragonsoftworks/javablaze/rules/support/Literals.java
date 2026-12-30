package com.dragonsoftworks.javablaze.rules.support;

import org.eclipse.jdt.internal.compiler.ast.ASTNode;
import org.eclipse.jdt.internal.compiler.ast.ArrayInitializer;
import org.eclipse.jdt.internal.compiler.ast.BinaryExpression;
import org.eclipse.jdt.internal.compiler.ast.CharLiteral;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.FieldDeclaration;
import org.eclipse.jdt.internal.compiler.ast.OperatorIds;
import org.eclipse.jdt.internal.compiler.ast.QualifiedNameReference;
import org.eclipse.jdt.internal.compiler.ast.SingleNameReference;
import org.eclipse.jdt.internal.compiler.ast.SingleTypeReference;
import org.eclipse.jdt.internal.compiler.ast.StringLiteral;
import org.eclipse.jdt.internal.compiler.ast.TypeDeclaration;
import org.eclipse.jdt.internal.compiler.classfmt.ClassFileConstants;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/** Strings as written in an annotation argument: literals and same-file constants. */
public final class Literals {
    private Literals() {}

    /**
     * A plain string literal as written between its quotes; concatenations and text blocks are not.
     */
    public static String literal(Expression e, char[] src) {
        if (e == null || e.getClass() != StringLiteral.class) {
            return null;
        }
        // a parenthesised literal's range includes the parentheses: find its own quotes
        int start = e.sourceStart;
        while (start < e.sourceEnd && src[start] != '"') {
            start++;
        }
        int end = e.sourceEnd;
        while (end > start && src[end] != '"') {
            end--;
        }
        return new String(src, start + 1, end - start - 1);
    }

    /**
     * A literal, a known constant, or a {@code +} of those; null when any part is unknown. {@code
     * known} gives the value of {@code NAME} or {@code Type.NAME}, or null.
     */
    public static String concat(Expression e, UnaryOperator<String> known, char[] src) {
        if (e instanceof BinaryExpression b
                && (b.bits & ASTNode.OperatorMASK) >> ASTNode.OperatorSHIFT == OperatorIds.PLUS) {
            String l = concat(b.left, known, src);
            String r = l == null ? null : concat(b.right, known, src);
            return r == null ? null : l + r;
        }
        String lit = literal(e, src);
        if (lit != null) {
            return lit;
        }
        if (e instanceof CharLiteral c) {
            return new String(src, c.sourceStart + 1, c.sourceEnd - c.sourceStart - 1);
        }
        if (e instanceof SingleNameReference s) {
            return known.apply(new String(s.token));
        }
        if (e instanceof QualifiedNameReference q) {
            return qualified(q, known);
        }
        return null;
    }

    /** {@code Cls.NAME} is known as that key (set by the project context). */
    private static String qualified(QualifiedNameReference q, UnaryOperator<String> known) {
        StringBuilder b = new StringBuilder();
        for (char[] token : q.tokens) {
            if (b.length() > 0) {
                b.append('.');
            }
            b.append(token);
        }
        return known.apply(b.toString());
    }

    /** The string constants a type declares, by name. */
    public static Map<String, String> consts(TypeDeclaration td, char[] src) {
        return consts(td, src, name -> null);
    }

    /** As above; a constant may be a concatenation of literals and constants already known. */
    public static Map<String, String> consts(
            TypeDeclaration td, char[] src, UnaryOperator<String> known) {
        Map<String, String> out = new HashMap<>();
        if (td.fields == null) {
            return out;
        }
        boolean inInterface = TypeDeclaration.kind(td.modifiers) == TypeDeclaration.INTERFACE_DECL;
        for (FieldDeclaration f : td.fields) {
            String c = constOf(f, inInterface, src, known);
            if (c != null) {
                out.put(new String(f.name), c);
            }
        }
        return out;
    }

    private static String constOf(
            FieldDeclaration f, boolean inInterface, char[] src, UnaryOperator<String> known) {
        if (!stringConst(f, inInterface)) {
            return null;
        }
        return concat(f.initialization, known, src);
    }

    private static boolean stringConst(FieldDeclaration f, boolean inInterface) {
        int sf = ClassFileConstants.AccStatic | ClassFileConstants.AccFinal;
        // an interface field is implicitly static final
        return ((f.modifiers & sf) == sf || inInterface)
                && f.type instanceof SingleTypeReference t
                && "String".equals(new String(t.token))
                && f.type.dimensions() == 0;
    }

    /** Whether a string constant names a value not known yet, so a later read may resolve it. */
    public static boolean pending(TypeDeclaration td, char[] src, UnaryOperator<String> known) {
        if (td.fields == null) {
            return false;
        }
        boolean inInterface = TypeDeclaration.kind(td.modifiers) == TypeDeclaration.INTERFACE_DECL;
        for (FieldDeclaration f : td.fields) {
            if (stringConst(f, inInterface)
                    && constOf(f, inInterface, src, known) == null
                    && namesValue(f.initialization)) {
                return true;
            }
        }
        return false;
    }

    private static boolean namesValue(Expression e) {
        if (e instanceof SingleNameReference || e instanceof QualifiedNameReference) {
            return true;
        }
        return e instanceof BinaryExpression b && (namesValue(b.left) || namesValue(b.right));
    }

    /** The strings an annotation value holds: one expression or an array of them. */
    public static void strings(
            Expression e, UnaryOperator<String> known, char[] src, List<String> out) {
        if (e instanceof ArrayInitializer ai) {
            if (ai.expressions != null) {
                for (Expression x : ai.expressions) {
                    strings(x, known, src, out);
                }
            }
            return;
        }
        String v = concat(e, known, src);
        if (v != null) {
            out.add(v);
        }
    }
}
