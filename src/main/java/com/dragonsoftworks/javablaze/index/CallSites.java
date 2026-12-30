package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr.LambdaParam;
import com.dragonsoftworks.javablaze.model.TExpr.Named;
import com.dragonsoftworks.javablaze.model.TExpr.Super;
import com.dragonsoftworks.javablaze.model.TExpr.This;
import com.dragonsoftworks.javablaze.model.TExpr.Unknown;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.eclipse.jdt.internal.compiler.ast.AllocationExpression;
import org.eclipse.jdt.internal.compiler.ast.ExplicitConstructorCall;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.LambdaExpression;
import org.eclipse.jdt.internal.compiler.ast.MessageSend;
import org.eclipse.jdt.internal.compiler.ast.ReferenceExpression;
import org.eclipse.jdt.internal.compiler.ast.TypeReference;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** The call sites of one file, and which argument of a call each lambda or reference is. */
final class CallSites {
    /** An argument position of a call: what a lambda or method reference was passed as. */
    record Passed(Site site, int arg) {}

    private static final Expression[] NO_ARGS = {};

    final List<Site> sites = new ArrayList<>();
    final Map<Site, List<ArgExpr>> argValues = new IdentityHashMap<>();
    private final Cursor cursor;
    private final ExpressionReader expressions;
    private final Map<LambdaExpression, Passed> lambdas = new IdentityHashMap<>();
    private final Map<ReferenceExpression, Passed> references = new IdentityHashMap<>();

    CallSites(Cursor cursor, ExpressionReader expressions) {
        this.cursor = Objects.requireNonNull(cursor);
        this.expressions = Objects.requireNonNull(expressions);
    }

    /** A constructor call {@code new T(...)} is a call site named {@code <init>}. */
    void allocation(AllocationExpression a) {
        Site site = new Site();
        site.ctx = cursor.ctx();
        site.line = cursor.line(a.type != null ? a.type.sourceStart : a.sourceStart);
        site.name = "<init>";
        if (a.type != null) {
            site.recv = new Named(Names.typePath(a.type));
        } else {
            // an enum constant with arguments builds its own enum
            site.recv = a.enumConstant != null ? new This() : new Unknown();
        }
        arguments(site, a.arguments);
        sites.add(site);
    }

    /** {@code super(...)} and {@code this(...)} as written call a constructor. */
    void constructorCall(ExplicitConstructorCall c) {
        Site site = new Site();
        site.ctx = cursor.ctx();
        site.line = cursor.line(c.sourceStart);
        site.name = "<init>";
        site.recv = c.isSuperAccess() ? new Super(null) : new This();
        arguments(site, c.arguments);
        sites.add(site);
    }

    void messageSend(MessageSend ms) {
        Site site = expressions.site(ms);
        site.ctx = cursor.ctx();
        // the exact engine's line: where the method name is, not where the expression starts
        site.line = cursor.line(Math.toIntExact(ms.nameSourcePosition >>> 32));
        site.name = new String(ms.selector);
        site.recv = expressions.read(ms.receiver);
        arguments(site, ms.arguments);
        sites.add(site);
    }

    void methodReference(ReferenceExpression re) {
        Site site = expressions.site(re);
        site.ctx = cursor.ctx();
        site.line = cursor.line(re.sourceStart);
        site.name = re.isConstructorReference() ? "<init>" : new String(re.selector);
        site.argc = -1;
        site.methodRef = true;
        Expression lhs = re.lhs;
        if (lhs instanceof TypeReference tr) {
            site.recv = new Named(Names.typePath(tr));
        } else {
            site.recv = expressions.read(lhs);
        }
        Passed at = references.get(re);
        if (at != null && !re.isConstructorReference()) {
            // what the functional parameter hands the referenced method picks the overload
            site.args.add(new LambdaParam(at.site(), at.arg(), 0));
        }
        sites.add(site);
    }

    /** Where the lambda is a call argument; null when it is not one. */
    Passed passed(LambdaExpression l) {
        return lambdas.get(l);
    }

    private void arguments(Site site, Expression[] args) {
        Expression[] given = Objects.requireNonNullElse(args, NO_ARGS);
        site.argc = given.length;
        for (int i = 0; i < site.argc; i++) {
            site.args.add(expressions.read(given[i]));
            if (given[i] instanceof LambdaExpression l) {
                lambdas.put(l, new Passed(site, i));
            } else if (given[i] instanceof ReferenceExpression r) {
                references.put(r, new Passed(site, i));
            }
        }
        if (cursor.file.test) {
            List<ArgExpr> values = new ArrayList<>();
            for (Expression e : given) {
                values.add(ArgExpr.of(e, cursor.src));
            }
            argValues.put(site, values);
        }
    }
}
