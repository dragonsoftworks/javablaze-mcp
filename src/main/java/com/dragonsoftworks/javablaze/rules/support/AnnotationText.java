package com.dragonsoftworks.javablaze.rules.support;

import org.eclipse.jdt.internal.compiler.ast.ASTNode;
import org.eclipse.jdt.internal.compiler.ast.Annotation;
import org.eclipse.jdt.internal.compiler.ast.ArrayInitializer;
import org.eclipse.jdt.internal.compiler.ast.BinaryExpression;
import org.eclipse.jdt.internal.compiler.ast.ClassLiteralAccess;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.MemberValuePair;
import org.eclipse.jdt.internal.compiler.ast.OperatorIds;
import org.eclipse.jdt.internal.compiler.ast.QualifiedNameReference;
import org.eclipse.jdt.internal.compiler.ast.SingleNameReference;
import org.eclipse.jdt.internal.compiler.ast.StringLiteral;
import org.eclipse.jdt.internal.compiler.ast.TypeReference;

import java.util.Arrays;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/** The strings written in an annotation, those of its arrays and nested annotations too. */
public final class AnnotationText {
    private AnnotationText() {}

    /** One string: the annotation and attribute that hold it, its value and its expression. */
    public interface Found {
        void at(String annotation, String attribute, String text, Expression expression);
    }

    /** Gives every string of the annotation that can be told. */
    public static void strings(Annotation a, UnaryOperator<String> consts, Found found) {
        String name = Names.annotationName(a);
        for (MemberValuePair p : a.memberValuePairs()) {
            walk(name, new String(p.name), p.value, consts, found);
        }
    }

    /** Gives every class literal of the annotation, as written. */
    public static void classes(Annotation a, Consumer<TypeReference> found) {
        for (MemberValuePair p : a.memberValuePairs()) {
            classesIn(p.value, found);
        }
    }

    private static void classesIn(Expression e, Consumer<TypeReference> found) {
        if (e instanceof ArrayInitializer ai) {
            for (Expression x : ai.expressions == null ? new Expression[0] : ai.expressions) {
                classesIn(x, found);
            }
        } else if (e instanceof Annotation nested) {
            classes(nested, found);
        } else if (e instanceof ClassLiteralAccess c) {
            found.accept(c.type);
        }
    }

    private static void walk(
            String annotation,
            String attribute,
            Expression e,
            UnaryOperator<String> consts,
            Found found) {
        if (e instanceof ArrayInitializer ai) {
            for (Expression x : ai.expressions == null ? new Expression[0] : ai.expressions) {
                walk(annotation, attribute, x, consts, found);
            }
        } else if (e instanceof Annotation nested) {
            strings(nested, consts, found);
        } else {
            String text = text(e, consts);
            if (text != null) {
                found.at(annotation, attribute, text, e);
            }
        }
    }

    /**
     * The value of a literal, a text block, a known constant or a {@code +} of those; null when any
     * part is unknown.
     */
    public static String text(Expression e, UnaryOperator<String> consts) {
        if (e instanceof StringLiteral s) {
            return new String(s.source());
        }
        if (e instanceof BinaryExpression b
                && (b.bits & ASTNode.OperatorMASK) >> ASTNode.OperatorSHIFT == OperatorIds.PLUS) {
            String left = text(b.left, consts);
            String right = left == null ? null : text(b.right, consts);
            return right == null ? null : left + right;
        }
        if (e instanceof SingleNameReference s) {
            return consts.apply(new String(s.token));
        }
        if (e instanceof QualifiedNameReference q) {
            return consts.apply(
                    Arrays.stream(q.tokens).map(String::new).collect(Collectors.joining(".")));
        }
        return null;
    }
}
