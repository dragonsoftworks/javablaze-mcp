package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class FieldUsersTest {

    private static String answer(Path root, String question) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Desk.java",
                """
                package p;
                class Desk extends Room {
                    private final Box box = new Box();
                    static Box shared = new Box();
                    int read() { return box.n; }
                    int chain() { return box.inner.n; }
                    void set() { box.inner.n = 3; }
                    int call() { return box.inner.size(); }
                    int lambda() { java.util.function.IntSupplier f = () -> box.n; return f.getAsInt(); }
                    int constant() { return shared.n; }
                    int outer() { return Desk.shared.n; }
                    int length() { return names.length; }
                    int parameter(Box box) { return box.n; }
                    int local() { Box box = new Box(); return box.inner.n; }
                }
                class Room { String[] names; }
                class Box { Inner inner = new Inner(); int n; }
                class Inner { int n; int size() { return n; } }
                """);
        return new Grammar(SourceIndex.build(root, 1)).answer(question);
    }

    @Test
    void aFieldThatStartsAChainIsUsed(@TempDir Path root) throws Exception {
        String r = answer(root, "used_by Desk.box");
        for (String user : new String[] {"read", "chain", "set", "call", "lambda"}) {
            assertTrue(r.contains("Desk." + user + "()"), user + "\n" + r);
        }
    }

    @Test
    void aLocalOrParameterThatStartsAChainIsNoField(@TempDir Path root) throws Exception {
        String r = answer(root, "used_by Desk.box");
        assertTrue(r.contains("used_by (5)"), r);
        assertFalse(r.contains("Desk.parameter") || r.contains("Desk.local"), r);
    }

    @Test
    void aStaticOrInheritedFieldThatStartsAChainIsUsed(@TempDir Path root) throws Exception {
        String shared = answer(root, "used_by Desk.shared");
        assertTrue(shared.contains("Desk.constant()") && shared.contains("Desk.outer()"), shared);
        assertTrue(answer(root, "used_by Room.names").contains("Desk.length()"));
    }
}
