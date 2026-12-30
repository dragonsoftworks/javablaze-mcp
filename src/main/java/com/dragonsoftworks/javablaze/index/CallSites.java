package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.model.TExpr.LambdaParam;
import com.dragonsoftworks.javablaze.model.TExpr.Named;
import com.dragonsoftworks.javablaze.model.TExpr.Super;
import com.dragonsoftworks.javablaze.model.TExpr.Taken;
import com.dragonsoftworks.javablaze.model.TExpr.This;
import com.dragonsoftworks.javablaze.model.TExpr.Unknown;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.eclipse.jdt.internal.compiler.ast.AllocationExpression;
import org.eclipse.jdt.internal.compiler.ast.ConditionalExpression;
import org.eclipse.jdt.internal.compiler.ast.ExplicitConstructorCall;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.LambdaExpression;
import org.eclipse.jdt.internal.compiler.ast.MessageSend;
import org.eclipse.jdt.internal.compiler.ast.QualifiedAllocationExpression;
import org.eclipse.jdt.internal.compiler.ast.ReferenceExpression;
import org.eclipse.jdt.internal.compiler.ast.TypeReference;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** The call sites of one file, and the type expected where a call or a lambda is written. */
final class CallSites {
    private static final Expression[] NO_ARGS = {};

    final List<Site> sites = new ArrayList<>();
    final Map<Site, List<ArgExpr>> argValues = new IdentityHashMap<>();
    private final Cursor cursor;
    private final ExpressionReader expressions;
    private final Map<LambdaExpression, TExpr> lambdas = new IdentityHashMap<>();
    private final Map<ReferenceExpression, TExpr> references = new IdentityHashMap<>();

    CallSites(Cursor cursor, ExpressionReader expressions) {
        this.cursor = Objects.requireNonNull(cursor);
        this.expressions = Objects.requireNonNull(expressions);
    }

    /** A constructor call {@code new T(...)} is a call site named {@code <init>}. */
    void allocation(AllocationExpression a) {
        Site site = expressions.site(a);
        site.ctx = cursor.ctx();
        site.line = cursor.line(a.type != null ? a.type.sourceStart : a.sourceStart);
        site.name = "<init>";
        if (a instanceof QualifiedAllocationExpression q && q.enclosingInstance != null) {
            site.recv = expressions.read(a);
        } else if (a.type != null) {
            site.recv = new Named(Names.typePath(a.type));
        } else {
            // an enum constant with arguments builds its own enum
            site.recv = a.enumConstant != null ? new This(null) : new Unknown();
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
        site.recv = c.isSuperAccess() ? new Super(null) : new This(null);
        arguments(site, c.arguments);
        sites.add(site);
    }

    /** The {@code super()} a constructor runs when it writes no constructor call. */
    void implicitSuper(FType type, Ctx ctx, int line) {
        if (type.supers.isEmpty() || type.isEnum || type.isRecord) {
            return;
        }
        Site site = new Site();
        site.ctx = ctx;
        site.line = line;
        site.name = "<init>";
        site.recv = new Super(null);
        site.unwritten = true;
        arguments(site, NO_ARGS);
        sites.add(site);
    }

    /**
     * A call without arguments the language makes with no name written: the {@code close()} of a
     * try-with-resources, the {@code iterator()} of a for-each.
     */
    void implicitCall(String name, TExpr receiver, Ctx ctx, int line) {
        Site site = new Site();
        site.ctx = ctx;
        site.line = line;
        site.name = name;
        site.recv = receiver;
        site.unwritten = true;
        sites.add(site);
    }

    /** A record pattern calls the accessor of the component at each position. */
    void recordPattern(TExpr record, int positions, int line) {
        for (int i = 0; i < positions; i++) {
            Site site = new Site();
            site.ctx = cursor.ctx();
            site.line = line;
            site.name = "";
            site.component = i;
            site.recv = record;
            site.unwritten = true; // the pattern's written type already names the record
            sites.add(site);
        }
    }

    void messageSend(MessageSend ms) {
        Site site = expressions.site(ms);
        site.ctx = cursor.ctx();
        // the exact engine's line: where the method name is, not where the expression starts
        site.line = cursor.line(Math.toIntExact(ms.nameSourcePosition >>> 32));
        site.name = new String(ms.selector);
        site.recv = expressions.read(ms.receiver);
        site.exactReceiver = ms.receiver instanceof AllocationExpression a && a.type != null;
        if (ms.typeArguments != null) {
            site.typeArgs = Arrays.stream(ms.typeArguments).map(Names::writtenInFull).toList();
        }
        arguments(site, ms.arguments);
        sites.add(site);
    }

    void methodReference(ReferenceExpression re) {
        Expression lhs = re.lhs;
        boolean array = lhs instanceof TypeReference t && t.dimensions() > 0;
        if (array && re.isConstructorReference()) {
            return; // {@code T[]::new} makes an array and calls no constructor
        }
        Site site = expressions.site(re);
        site.ctx = cursor.ctx();
        site.line = cursor.line(re.sourceStart);
        site.name = re.isConstructorReference() ? "<init>" : new String(re.selector);
        site.argc = -1;
        site.methodRef = true;
        if (lhs instanceof TypeReference tr) {
            site.recv =
                    array ? ExpressionReader.declaredOrArray(tr) : new Named(Names.typePath(tr));
        } else {
            site.recv = expressions.read(lhs);
            site.exactReceiver = lhs instanceof AllocationExpression a && a.type != null;
        }
        TExpr expected = references.get(re);
        if (expected != null) {
            site.wanted = expected;
            if (!re.isConstructorReference()) {
                // what the functional parameter hands the referenced method picks the overload
                site.args.add(new LambdaParam(expected, 0));
            }
        }
        sites.add(site);
    }

    /** The type expected where the lambda is written; null when nothing says. */
    TExpr wanted(LambdaExpression l) {
        return lambdas.get(l);
    }

    /** Notes the type expected where an expression is written, on either branch of a choice. */
    void want(Expression e, TExpr type) {
        switch (e) {
            case ConditionalExpression c -> {
                want(c.valueIfTrue, type);
                want(c.valueIfFalse, type);
            }
            case LambdaExpression l -> lambdas.put(l, type);
            case MessageSend ms -> expressions.site(ms).wanted = type;
            case ReferenceExpression r -> references.put(r, type);
            case AllocationExpression a when ExpressionReader.diamond(a) ->
                    expressions.site(a).wanted = type;
            case null, default -> {}
        }
    }

    private void arguments(Site site, Expression[] args) {
        Expression[] given = Objects.requireNonNullElse(args, NO_ARGS);
        site.argc = given.length;
        for (int i = 0; i < site.argc; i++) {
            site.args.add(expressions.read(given[i]));
            Taken at = new Taken(site, i);
            want(given[i], at);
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
