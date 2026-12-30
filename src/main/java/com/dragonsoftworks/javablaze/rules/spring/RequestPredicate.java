package com.dragonsoftworks.javablaze.rules.spring;

import com.dragonsoftworks.javablaze.rules.Endpoint;

import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.FieldReference;
import org.eclipse.jdt.internal.compiler.ast.MessageSend;
import org.eclipse.jdt.internal.compiler.ast.QualifiedNameReference;
import org.eclipse.jdt.internal.compiler.ast.SingleNameReference;

import java.util.Set;

/**
 * What a request predicate expression of a functional route says: {@code GET("/p")}, {@code
 * path("/x")}, {@code method(POST)}, {@code accept(..)} and their {@code and}.
 *
 * @param verb the verb it asks for, or null when it names none
 * @param path the path it asks for, {@code ""} when it names none, null when it cannot be read
 */
record RequestPredicate(String verb, String path) {

    static final Set<String> VERBS =
            Set.of("GET", "POST", "PUT", "DELETE", "PATCH", "HEAD", "OPTIONS");

    /** The factories that ask for neither a verb nor a path. */
    private static final Set<String> OTHER =
            Set.of(
                    "accept",
                    "contentType",
                    "headers",
                    "param",
                    "queryParam",
                    "pathExtension",
                    "version",
                    "all");

    /** The predicate the expression writes, or null when it is not one known here. */
    static RequestPredicate of(Expression e) {
        if (!(e instanceof MessageSend call)) {
            return null;
        }
        String name = new String(call.selector);
        Expression arg =
                call.arguments != null && call.arguments.length == 1 ? call.arguments[0] : null;
        if (VERBS.contains(name)) {
            return new RequestPredicate(name, SpringFunctional.literal(arg));
        }
        if (arg == null) {
            return null;
        }
        return switch (name) {
            case "path" -> new RequestPredicate(null, SpringFunctional.literal(arg));
            case "method" -> new RequestPredicate(verbName(arg), "");
            case "and" -> both(of(call.receiver), of(arg));
            default -> OTHER.contains(name) ? new RequestPredicate(null, "") : null;
        };
    }

    /**
     * Both sides hold. The path is the one a side states; with none stated, a side not known here
     * leaves it unread.
     */
    private static RequestPredicate both(RequestPredicate a, RequestPredicate b) {
        if (a == null && b == null) {
            return null;
        }
        RequestPredicate none = new RequestPredicate(null, "");
        RequestPredicate l = a == null ? none : a;
        RequestPredicate r = b == null ? none : b;
        String path = l.path == null || !l.path.isEmpty() ? l.path : r.path;
        if ((a == null || b == null) && "".equals(path)) {
            path = null;
        }
        return new RequestPredicate(l.verb == null ? r.verb : l.verb, path);
    }

    /** The path a route or scope argument writes: a literal, or what its predicate says. */
    static String pathOf(Expression e) {
        String literal = SpringFunctional.literal(e);
        RequestPredicate predicate = literal == null ? of(e) : null;
        return predicate == null ? literal : predicate.path;
    }

    /** The prefix of a scope joined to the outer one; null when either cannot be read. */
    static String under(String outer, String path) {
        if (outer == null || path == null) {
            return null;
        }
        return path.isEmpty() ? outer : Endpoint.joinPath(outer, path);
    }

    private static String verbName(Expression e) {
        String name =
                switch (e) {
                    case SingleNameReference n -> new String(n.token);
                    case QualifiedNameReference q -> new String(q.tokens[q.tokens.length - 1]);
                    case FieldReference f -> new String(f.token);
                    default -> null;
                };
        return name != null && VERBS.contains(name) ? name : null;
    }
}
