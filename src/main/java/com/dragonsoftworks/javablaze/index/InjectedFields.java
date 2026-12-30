package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.Wire;
import com.dragonsoftworks.javablaze.rules.spring.SpringRules;

import org.eclipse.jdt.internal.compiler.ast.Assignment;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.FieldReference;
import org.eclipse.jdt.internal.compiler.ast.MessageSend;
import org.eclipse.jdt.internal.compiler.ast.QualifiedNameReference;
import org.eclipse.jdt.internal.compiler.ast.SingleNameReference;
import org.eclipse.jdt.internal.compiler.ast.ThisReference;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** The fields a constructor or an injected method fills from its parameters. */
final class InjectedFields {

    private InjectedFields() {}

    /** A parameter's annotations follow the bean to the field the method assigns it to. */
    static void assigned(@Nullable FMethod m, Assignment a) {
        if (m == null || !(checked(a.expression) instanceof SingleNameReference r)) {
            return;
        }
        String field = assignedField(a.lhs);
        if (field == null) {
            return;
        }
        String param = new String(r.token);
        if (!m.paramNames.contains(param)) {
            return;
        }
        if (injectedParam(m, param)) {
            m.owner
                    .wires
                    .computeIfAbsent(field, k -> new ArrayList<>())
                    .add(new Wire(param, m.paramMarkers.getOrDefault(param, List.of()), m));
        }
    }

    /** The value that {@code Objects.requireNonNull} hands on. */
    private static Expression checked(Expression e) {
        return e instanceof MessageSend ms
                        && ms.arguments != null
                        && "requireNonNull".equals(new String(ms.selector))
                ? ms.arguments[0]
                : e;
    }

    private static String assignedField(Expression lhs) {
        if (lhs instanceof FieldReference f) {
            return f.receiver == null || f.receiver instanceof ThisReference
                    ? new String(f.token)
                    : null;
        }
        if (lhs instanceof QualifiedNameReference q
                && q.tokens.length == 2
                && "this".equals(new String(q.tokens[0]))) {
            return new String(q.tokens[1]);
        }
        return lhs instanceof SingleNameReference s ? new String(s.token) : null;
    }

    private static boolean injectedParam(FMethod m, String param) {
        if ("<init>".equals(m.name)) {
            return true;
        }
        if (m.annotations.stream().anyMatch(SpringRules.INJECTORS::contains)) {
            return true;
        }
        int at = m.paramNames.indexOf(param);
        if (at < 0 || at >= m.paramAnnotations.size()) {
            return false;
        }
        return m.paramAnnotations.get(at).keySet().stream()
                .anyMatch(a ->
                        SpringRules.INJECTORS.contains(a) || SpringRules.WIRE_NAMERS.contains(a));
    }
}
