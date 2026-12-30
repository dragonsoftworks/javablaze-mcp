package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.eclipse.jdt.internal.compiler.ast.Assignment;
import org.eclipse.jdt.internal.compiler.ast.CastExpression;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.FieldDeclaration;
import org.eclipse.jdt.internal.compiler.ast.FieldReference;
import org.eclipse.jdt.internal.compiler.ast.LocalDeclaration;
import org.eclipse.jdt.internal.compiler.ast.MessageSend;
import org.eclipse.jdt.internal.compiler.ast.SingleNameReference;
import org.eclipse.jdt.internal.compiler.ast.ThisReference;

import java.util.HashMap;
import java.util.Map;

/** Base paths of test request specifications written into fields, locals and assignments. */
final class RequestBases {

    private RequestBases() {}

    static ArgExpr basePath(Expression e, char[] src) {
        if (e == null) {
            return null;
        }
        if (e instanceof CastExpression c) {
            return basePath(c.expression, src);
        }
        if (!(e instanceof MessageSend ms)) {
            return null;
        }
        String selector = new String(ms.selector);
        if (("basePath".equals(selector) || "setBasePath".equals(selector))
                && ms.arguments != null
                && ms.arguments.length >= 1) {
            ArgExpr value = ArgExpr.of(ms.arguments[0], src);
            if (!(value instanceof ArgExpr.Unknown)) {
                return value;
            }
        }
        return basePath(ms.receiver, src);
    }

    static void captureLocal(Cursor cursor, LocalDeclaration ld) {
        if (!cursor.file.test || ld.initialization == null || !cursor.inside()) {
            return;
        }
        Ctx ctx = cursor.ctx();
        if (ctx.method == null) {
            return;
        }
        String name = new String(ld.name);
        Map<String, ArgExpr> values =
                cursor.localDefs.computeIfAbsent(ctx.method, k -> new HashMap<>());
        String type = ld.type == null ? null : Names.typeName(ld.type);
        if (type == null || "String".equals(type) || "var".equals(type)) {
            ArgExpr value = ArgExpr.of(ld.initialization, cursor.src);
            if (!(value instanceof ArgExpr.Unknown)) {
                values.putIfAbsent(name, value);
            }
        }
        ArgExpr base = basePath(ld.initialization, cursor.src);
        if (base != null) {
            values.putIfAbsent("#" + name, base);
        }
    }

    static void captureAssignment(Cursor cursor, Assignment a) {
        if (!cursor.file.test || !cursor.inside()) {
            return;
        }
        ArgExpr base = basePath(a.expression, cursor.src);
        if (base == null) {
            return;
        }
        String name = assignedName(a.lhs);
        if (name == null) {
            return;
        }
        Ctx ctx = cursor.ctx();
        if (ctx.method != null) {
            cursor.localDefs
                    .computeIfAbsent(ctx.method, k -> new HashMap<>())
                    .putIfAbsent("#" + name, base);
        }
        if (!cursor.types.isEmpty()) {
            FType type = cursor.types.get(cursor.types.size() - 1);
            if (type.member(name) != null) {
                cursor.constDefs
                        .computeIfAbsent(type, k -> new HashMap<>())
                        .putIfAbsent("#" + name, base);
            }
        }
    }

    static void captureField(Cursor cursor, FieldDeclaration fd) {
        if (!cursor.file.test || fd.initialization == null || cursor.types.isEmpty()) {
            return;
        }
        ArgExpr base = basePath(fd.initialization, cursor.src);
        if (base == null) {
            return;
        }
        FType type = cursor.types.get(cursor.types.size() - 1);
        cursor.constDefs
                .computeIfAbsent(type, k -> new HashMap<>())
                .putIfAbsent("#" + new String(fd.name), base);
    }

    private static String assignedName(Expression lhs) {
        if (lhs instanceof SingleNameReference n) {
            return new String(n.token);
        }
        if (lhs instanceof FieldReference f && f.receiver instanceof ThisReference) {
            return new String(f.token);
        }
        return null;
    }
}
