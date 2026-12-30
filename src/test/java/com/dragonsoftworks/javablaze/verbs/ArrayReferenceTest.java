package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** A method reference on an array type calls no method of the element type. */
class ArrayReferenceTest {

    @Test
    void anArrayReferenceUsesTheTypeButCallsNoneOfItsMembers(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Token.java",
                "package p; public class Token { public Token() {} public Token(int i) {}\n"
                        + "  public Token clone() { return this; } }");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; import java.util.stream.Stream; import java.util.function.Function;\n"
                        + "@Entity class Use {\n"
                        + "  Object[] go(Stream<Token> s) { return s.toArray(Token[]::new); }\n"
                        + "  Object[] full(Stream<Token> s) { return s.toArray(p.Token[]::new); }\n"
                        + "  Function<Token[], Token[]> copy() { return Token[]::clone; }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        for (String member : new String[] {"Token()", "Token(int)", "Token.clone"}) {
            String users = g.answer("used_by " + member);
            assertFalse(users.contains("Use."), member + "\n" + users);
        }
        String calls = g.answer("calls Use.go");
        assertFalse(calls.contains("Token"), calls);
        String type = g.answer("used_by Token");
        assertTrue(type.contains("Use.go"), type);
    }
}
