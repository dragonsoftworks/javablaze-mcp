package com.dragonsoftworks.javablaze.index.web.ts;

import org.jspecify.annotations.Nullable;

/** What an {@code instanceof} test around or before a name proves it to be. */
final class Narrowing {

    private Narrowing() {}

    /** The class an {@code instanceof} around or before a node proves a name to be, or null. */
    static @Nullable Node narrowed(Node at, String name) {
        Node below = at;
        for (Node n = at.parent; n != null && !n.is(Scopes.FUNCTIONS); below = n, n = n.parent) {
            Node test = guarding(n, below);
            Node c = test == null ? null : proved(test, name);
            if (c == null && n.is("statement_block")) {
                c = ruledOut(n, below, name);
            }
            if (c != null) {
                return c;
            }
        }
        return null;
    }

    /** The test that held for a child of a node to run, or null. */
    private static @Nullable Node guarding(Node n, Node below) {
        if (n.is("binary_expression") && n.of("&&") != null && below == n.get("right")) {
            return n.get("left");
        }
        boolean branch =
                n.is("if_statement", "ternary_expression") && below == n.get("consequence");
        return branch ? n.get("condition") : null;
    }

    /** The class an {@code if (!(e instanceof X)) return;} before a statement leaves for it. */
    private static @Nullable Node ruledOut(Node block, Node below, String name) {
        for (Node s : block.children) {
            if (s == below) {
                break;
            }
            Node not =
                    s.is("if_statement") && leaves(s.get("consequence"))
                            ? s.get("condition").first()
                            : null;
            boolean negated = not != null && not.is("unary_expression") && not.of("!") != null;
            Node c = negated ? proved(not.get("argument"), name) : null;
            if (c != null) {
                return c;
            }
        }
        return null;
    }

    private static boolean leaves(Node s) {
        Node last =
                s.is("statement_block") && !s.parts().isEmpty()
                        ? s.parts().get(s.parts().size() - 1)
                        : s;
        return last.is(
                "return_statement", "throw_statement", "continue_statement", "break_statement");
    }

    /** The class {@code name instanceof X} names in a test, alone or in a chain of {@code &&}. */
    private static @Nullable Node proved(Node test, String name) {
        if (test.is("parenthesized_expression")) {
            return proved(test.first(), name);
        }
        if (!test.is("binary_expression")) {
            return null;
        }
        if (test.of("&&") != null) {
            Node left = proved(test.get("left"), name);
            return left != null ? left : proved(test.get("right"), name);
        }
        return test.of("instanceof") != null && test.get("left").text.equals(name)
                ? test.get("right")
                : null;
    }
}
