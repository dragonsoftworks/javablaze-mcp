package com.dragonsoftworks.javablaze.rules.spring;

import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.rules.Endpoint;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.eclipse.jdt.internal.compiler.ASTVisitor;
import org.eclipse.jdt.internal.compiler.ast.AbstractMethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.AllocationExpression;
import org.eclipse.jdt.internal.compiler.ast.Block;
import org.eclipse.jdt.internal.compiler.ast.CompilationUnitDeclaration;
import org.eclipse.jdt.internal.compiler.ast.ConstructorDeclaration;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.LambdaExpression;
import org.eclipse.jdt.internal.compiler.ast.MessageSend;
import org.eclipse.jdt.internal.compiler.ast.MethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.QualifiedNameReference;
import org.eclipse.jdt.internal.compiler.ast.ReferenceExpression;
import org.eclipse.jdt.internal.compiler.ast.ReturnStatement;
import org.eclipse.jdt.internal.compiler.ast.SingleNameReference;
import org.eclipse.jdt.internal.compiler.ast.StringLiteral;
import org.eclipse.jdt.internal.compiler.ast.ThisReference;
import org.eclipse.jdt.internal.compiler.ast.TypeDeclaration;
import org.eclipse.jdt.internal.compiler.ast.TypeReference;
import org.eclipse.jdt.internal.compiler.lookup.BlockScope;
import org.eclipse.jdt.internal.compiler.lookup.ClassScope;
import org.eclipse.jdt.internal.compiler.lookup.CompilationUnitScope;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntUnaryOperator;

/**
 * Functional routes of one file: {@code route()...GET("/p", handler)...build()} chains, {@code
 * route(GET("/p"), handler)} and {@code andRoute}, under a literal {@code nest(path("/x"), chain)}.
 * Only what the written code says; a path or handler that is not a literal or a method reference is
 * named unknown.
 */
public final class SpringFunctional {

    static final String OUTSIDE = "(initializer)";

    private static final Set<String> VERBS =
            Set.of("GET", "POST", "PUT", "DELETE", "PATCH", "HEAD", "OPTIONS");

    private SpringFunctional() {}

    /** The routes of the unit, in source order. */
    static List<Route> extract(CompilationUnitDeclaration cu, String path, IntUnaryOperator line) {
        List<Route> out = new ArrayList<>();
        if (cu.types == null) {
            return out;
        }
        Walk walk = new Walk(path, line, out);
        for (TypeDeclaration td : cu.types) {
            td.traverse(walk, cu.scope);
        }
        return out;
    }

    /**
     * The factory name and string literal of a body that is only {@code return f("lit")}, as {@code
     * [factory, literal]}, or empty.
     */
    public static String[] returnedLiteralCall(AbstractMethodDeclaration md) {
        if (md.statements != null
                && md.statements.length == 1
                && md.statements[0] instanceof ReturnStatement ret
                && ret.expression instanceof AllocationExpression made) {
            return allocation(made);
        }
        if (md.statements == null
                || md.statements.length != 1
                || !(md.statements[0] instanceof ReturnStatement r)
                || !(r.expression instanceof MessageSend call)
                || call.arguments == null
                || call.arguments.length != 1) {
            return new String[0];
        }
        String lit = literal(call.arguments[0]);
        return lit == null ? new String[0] : new String[] {new String(call.selector), lit};
    }

    /** {@code [new Type, a/b]} for {@code new Type("a", "b")}, else empty. */
    private static String[] allocation(AllocationExpression made) {
        String a =
                made.arguments != null && made.arguments.length == 2
                        ? literal(made.arguments[0])
                        : null;
        String b = a == null ? null : literal(made.arguments[1]);
        return b == null || made.type == null
                ? new String[0]
                : new String[] {"new " + new String(made.type.getLastToken()), a + "/" + b};
    }

    private static String literal(Expression e) {
        return e != null && e.getClass() == StringLiteral.class
                ? new String(((StringLiteral) e).source())
                : null;
    }

    private static final class Walk extends ASTVisitor {
        private final String file;
        private final IntUnaryOperator line;
        private final List<Route> out;
        private final List<String> types = new ArrayList<>();
        private final List<String> methods = new ArrayList<>();
        private final Map<MessageSend, String> nested = new IdentityHashMap<>();

        Walk(String file, IntUnaryOperator line, List<Route> out) {
            this.file = file;
            this.line = line;
            this.out = out;
        }

        private boolean enterType(TypeDeclaration td) {
            boolean anon =
                    (td.bits & org.eclipse.jdt.internal.compiler.ast.ASTNode.IsAnonymousType) != 0;
            types.add(anon ? "<anon>" : new String(td.name));
            methods.add(OUTSIDE);
            return true;
        }

        private void exitType() {
            types.remove(types.size() - 1);
            methods.remove(methods.size() - 1);
        }

        @Override
        public boolean visit(TypeDeclaration td, CompilationUnitScope s) {
            return enterType(td);
        }

        @Override
        public void endVisit(TypeDeclaration td, CompilationUnitScope s) {
            exitType();
        }

        @Override
        public boolean visit(TypeDeclaration td, ClassScope s) {
            return enterType(td);
        }

        @Override
        public void endVisit(TypeDeclaration td, ClassScope s) {
            exitType();
        }

        @Override
        public boolean visit(TypeDeclaration td, BlockScope s) {
            return enterType(td);
        }

        @Override
        public void endVisit(TypeDeclaration td, BlockScope s) {
            exitType();
        }

        private boolean enterMethod(String name) {
            methods.set(methods.size() - 1, name);
            return true;
        }

        private void exitMethod() {
            methods.set(methods.size() - 1, OUTSIDE);
        }

        @Override
        public boolean visit(MethodDeclaration md, ClassScope s) {
            return enterMethod(new String(md.selector));
        }

        @Override
        public void endVisit(MethodDeclaration md, ClassScope s) {
            exitMethod();
        }

        @Override
        public boolean visit(ConstructorDeclaration md, ClassScope s) {
            return enterMethod("<init>");
        }

        @Override
        public void endVisit(ConstructorDeclaration md, ClassScope s) {
            exitMethod();
        }

        @Override
        public boolean visit(MessageSend ms, BlockScope s) {
            String name = new String(ms.selector);
            int argc = ms.arguments == null ? 0 : ms.arguments.length;
            if ("nest".equals(name) && argc == 2) {
                nest(ms);
            } else if (VERBS.contains(name) && argc >= 1 && chainOfRoute(ms)) {
                add(ms, name, ms.arguments[0], argc > 1 ? ms.arguments[1] : null);
            } else if (("route".equals(name) || "andRoute".equals(name))
                    && argc == 2
                    && ms.arguments[0] instanceof MessageSend p
                    && VERBS.contains(new String(p.selector))) {
                add(ms, new String(p.selector), predicatePath(p), ms.arguments[1]);
            }
            return true;
        }

        private Expression predicatePath(MessageSend p) {
            return p.arguments != null && p.arguments.length == 1 ? p.arguments[0] : null;
        }

        /**
         * nest(path("/x") or "/x", chain or lambda): the calls inside carry the prefix, joined to
         * an outer one. A prefix that is not a literal marks them unknown.
         */
        private void nest(MessageSend ms) {
            String lit = prefixLiteral(ms.arguments[0]);
            String outer = nested.getOrDefault(ms, "");
            String prefix = lit == null || outer == null ? null : Endpoint.joinPath(outer, lit);
            Expression body = ms.arguments[1];
            if (!(body instanceof LambdaExpression lam)) {
                mark(body, prefix);
            } else if (lam.body() instanceof Block block) {
                markBlock(block, prefix);
            } else {
                mark(lam.body(), prefix);
            }
        }

        private void markBlock(Block block, String prefix) {
            if (block.statements == null) {
                return;
            }
            for (Object st : block.statements) {
                mark(st instanceof ReturnStatement r ? r.expression : st, prefix);
            }
        }

        private static String prefixLiteral(Expression pred) {
            if (pred instanceof MessageSend p
                    && "path".equals(new String(p.selector))
                    && p.arguments != null
                    && p.arguments.length == 1) {
                return literal(p.arguments[0]);
            }
            return literal(pred);
        }

        private void mark(Object node, String prefix) {
            Object chain = node;
            while (chain instanceof MessageSend m) {
                nested.put(m, prefix);
                chain = m.receiver;
            }
        }

        /** The receiver chain ends in a call named route: a router function builder. */
        private boolean chainOfRoute(MessageSend ms) {
            MessageSend root = null;
            Expression r = ms.receiver;
            while (r instanceof MessageSend m) {
                root = m;
                r = m.receiver;
            }
            return nested.containsKey(ms)
                    || root != null && "route".equals(new String(root.selector));
        }

        private void add(MessageSend ms, String verb, Expression pathArg, Expression handler) {
            boolean bare =
                    pathArg instanceof ReferenceExpression || pathArg instanceof LambdaExpression;
            if (bare) {
                handler = pathArg;
            }
            String lit = bare ? "" : literal(pathArg);
            String prefix = nested.getOrDefault(ms, "");
            boolean known = lit != null && prefix != null;
            String path = known ? Endpoint.joinPath(prefix, lit) : "";
            int l = line.applyAsInt((int) (ms.nameSourcePosition >>> 32));
            String owner = String.join(".", types);
            String enclosing = methods.get(methods.size() - 1);
            if (handler instanceof ReferenceExpression re) {
                out.add(
                        new Route(
                                verb,
                                path,
                                file,
                                l,
                                new String(re.selector),
                                owner,
                                receiver(re.lhs),
                                0,
                                enclosing));
            } else if (handler instanceof LambdaExpression) {
                int end = line.applyAsInt(handler.sourceEnd);
                out.add(new Route(verb, path, file, l, null, owner, null, end, enclosing));
            } else {
                out.add(
                        new Route(
                                verb,
                                path,
                                file,
                                l,
                                null,
                                owner,
                                null,
                                0,
                                enclosing));
            }
        }

        /** The name left of {@code ::}: null for this, else the variable or type as written. */
        private static String receiver(Expression lhs) {
            if (lhs instanceof ThisReference) {
                return null;
            }
            if (lhs instanceof SingleNameReference n) {
                return new String(n.token);
            }
            if (lhs instanceof QualifiedNameReference q) {
                return new String(q.tokens[q.tokens.length - 1]);
            }
            if (lhs instanceof TypeReference tr) {
                return Names.typeName(tr);
            }
            return "(unknown)";
        }
    }
}
