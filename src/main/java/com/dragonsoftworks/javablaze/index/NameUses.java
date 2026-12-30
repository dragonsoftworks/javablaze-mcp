package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.MemberUse;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.model.TExpr.Name;
import com.dragonsoftworks.javablaze.model.TExpr.QName;
import com.dragonsoftworks.javablaze.model.TypeUse;

import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.FieldReference;
import org.eclipse.jdt.internal.compiler.ast.QualifiedNameReference;
import org.eclipse.jdt.internal.compiler.ast.SingleNameReference;
import org.eclipse.jdt.internal.compiler.ast.TypeReference;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** The types and members one file names, outside its declarations. */
final class NameUses {
    final List<TypeUse> types = new ArrayList<>();
    final List<MemberUse> members = new ArrayList<>();
    private final Set<String> seen = new HashSet<>();
    private final Map<SingleNameReference, Expression> caseSelectors = new IdentityHashMap<>();
    private final Cursor cursor;
    private final ExpressionReader expressions;

    NameUses(Cursor cursor, ExpressionReader expressions) {
        this.cursor = Objects.requireNonNull(cursor);
        this.expressions = Objects.requireNonNull(expressions);
    }

    /** A bare case label names a member of the selector's type. */
    void caseLabel(SingleNameReference label, Expression selector) {
        caseSelectors.put(label, selector);
    }

    /** A written type, and each qualifier before it that may name an outer type. */
    void type(TypeReference tr) {
        if (!cursor.inside() || tr.getTypeName() == null) {
            return;
        }
        int line = cursor.line(tr.sourceStart);
        StringBuilder path = new StringBuilder();
        for (char[] token : tr.getTypeName()) {
            typeUse(path, new String(token), line, false);
        }
    }

    /** Appends the segment to the path and records it once per line. */
    private void typeUse(StringBuilder path, String simple, int line, boolean expression) {
        if (path.length() > 0) {
            path.append('.');
        }
        path.append(simple);
        if (!simple.isEmpty()
                && Character.isUpperCase(simple.charAt(0))
                && seen.add(path + ":" + line + ":" + expression)) {
            types.add(new TypeUse(cursor.ctx(), line, simple, path.toString(), expression));
        }
    }

    /** The segments of a name in value position that may be types; a local never starts one. */
    private void namedUse(char[][] tokens, int pos) {
        if (!cursor.inside() || LocalScopes.is(cursor.ctx(), new String(tokens[0]), pos)) {
            return;
        }
        StringBuilder path = new StringBuilder();
        for (char[] token : tokens) {
            typeUse(path, new String(token), cursor.line(pos), true);
        }
    }

    /** A name that may be a member; a local or parameter is never one. */
    private void memberUse(String name, int pos, TExpr owner, int nameAt) {
        if (!cursor.inside() || (owner == null && LocalScopes.is(cursor.ctx(), name, pos))) {
            return;
        }
        members.add(new MemberUse(cursor.ctx(), cursor.line(nameAt), name, owner));
    }

    void single(SingleNameReference n) {
        Expression sel = caseSelectors.get(n);
        if (sel == null) {
            namedUse(new char[][] {n.token}, n.sourceStart);
        }
        memberUse(
                new String(n.token),
                n.sourceStart,
                sel == null ? null : expressions.read(sel),
                n.sourceStart);
    }

    void qualified(QualifiedNameReference q) {
        namedUse(q.tokens, q.sourceStart);
        List<String> ids = new ArrayList<>();
        for (char[] t : q.tokens) {
            ids.add(new String(t));
        }
        memberUse(ids.get(0), q.sourceStart, null, q.sourceStart);
        for (int i = 1; i < ids.size(); i++) {
            TExpr owner =
                    i == 1
                            ? new Name(ids.get(0), q.sourceStart)
                            : new QName(List.copyOf(ids.subList(0, i)), q.sourceStart);
            memberUse(
                    ids.get(i), q.sourceStart, owner, Math.toIntExact(q.sourcePositions[i] >>> 32));
        }
    }

    void field(FieldReference f) {
        memberUse(
                new String(f.token),
                0,
                expressions.read(f.receiver),
                Math.toIntExact(f.nameSourcePosition >>> 32));
    }
}
