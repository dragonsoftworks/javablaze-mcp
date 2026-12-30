package com.dragonsoftworks.javablaze.rules.spring;

import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.rules.Endpoint;
import com.dragonsoftworks.javablaze.rules.support.Names;
import com.dragonsoftworks.javablaze.rules.support.TypeVisitor;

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

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntUnaryOperator;

/**
 * Functional routes of one file: {@code route()...GET("/p", handler)...build()} chains, {@code
 * route(GET("/p"), handler)} and {@code andRoute}, under a literal {@code nest(path("/x"), chain)}
 * or {@code path("/x", lambda)}. Only what the written code says; a path or handler that is not a
 * literal or a method reference is named unknown.
 */
public final class SpringFunctional {

    /** The enclosing name of code outside every method. */
    public static final String OUTSIDE = "(initializer)";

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

    static String literal(Expression e) {
        return e instanceof StringLiteral s && s.getClass() == StringLiteral.class
                ? new String(s.source())
                : null;
    }

    private static final class Walk extends TypeVisitor {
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

        @Override
        protected boolean enterType(TypeDeclaration td) {
            boolean anon =
                    (td.bits & org.eclipse.jdt.internal.compiler.ast.ASTNode.IsAnonymousType) != 0;
            types.add(anon ? "<anon>" : new String(td.name));
            methods.add(OUTSIDE);
            return true;
        }

        @Override
        protected void exitType() {
            types.remove(types.size() - 1);
            methods.remove(methods.size() - 1);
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
            if (argc == 2 && opensScope(ms, name)) {
                nest(ms);
            } else if (RequestPredicate.VERBS.contains(name) && argc >= 1 && chainOfRoute(ms)) {
                verbCall(ms, name);
            } else if (("route".equals(name) || "andRoute".equals(name)) && argc == 2) {
                RequestPredicate p = RequestPredicate.of(ms.arguments[0]);
                if (p != null && p.verb() != null) {
                    add(ms, p.verb(), p.path(), ms.arguments[1]);
                }
            }
            return true;
        }

        /** The builder's {@code GET(..)}: a path or predicate, unless the handler comes first. */
        private void verbCall(MessageSend ms, String verb) {
            Expression first = ms.arguments[0];
            boolean bare = isFunction(first);
            add(
                    ms,
                    verb,
                    bare ? "" : RequestPredicate.pathOf(first),
                    bare ? first : handlerAfterPath(ms.arguments));
        }

        /**
         * The first function after the path: predicates stand before it, springdoc's operation
         * lambda after it. Without one, the last argument.
         */
        private static Expression handlerAfterPath(Expression[] args) {
            for (int i = 1; i < args.length; i++) {
                if (isFunction(args[i])) {
                    return args[i];
                }
            }
            return args.length > 1 ? args[args.length - 1] : null;
        }

        private static boolean isFunction(Expression e) {
            return e instanceof ReferenceExpression || e instanceof LambdaExpression;
        }

        /** {@code nest(predicate, routes)}, or the builder's {@code path(prefix, lambda)}. */
        private boolean opensScope(MessageSend ms, String name) {
            return "nest".equals(name)
                    || "path".equals(name)
                            && ms.arguments[1] instanceof LambdaExpression
                            && chainOfRoute(ms);
        }

        /**
         * The calls inside a scope carry the path its predicate or literal names, joined to an
         * outer one. A path that cannot be read marks them unknown.
         */
        private void nest(MessageSend ms) {
            String prefix =
                    RequestPredicate.under(
                            nested.getOrDefault(ms, ""), RequestPredicate.pathOf(ms.arguments[0]));
            Expression body = ms.arguments[1];
            if (body instanceof LambdaExpression lam) {
                if (lam.body() instanceof Block block) {
                    markBlock(block, prefix);
                } else {
                    mark(lam.body(), prefix);
                }
            } else {
                mark(body, prefix);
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

        private void add(MessageSend ms, String verb, String lit, Expression handler) {
            String prefix = nested.getOrDefault(ms, "");
            boolean known = lit != null && prefix != null;
            String path = known ? Endpoint.joinPath(prefix, lit) : "";
            int l = line.applyAsInt(Math.toIntExact(ms.nameSourcePosition >>> 32));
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
                                enclosing,
                                null));
            } else if (handler instanceof LambdaExpression) {
                int end = line.applyAsInt(handler.sourceEnd);
                out.add(new Route(verb, path, file, l, null, owner, null, end, enclosing, null));
            } else {
                out.add(new Route(verb, path, file, l, null, owner, null, 0, enclosing, null));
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
            return lhs.toString();
        }
    }
}
