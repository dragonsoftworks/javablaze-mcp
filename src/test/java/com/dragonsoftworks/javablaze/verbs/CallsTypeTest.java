package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** {@code calls <Type>} answers what the type's methods call, like {@code used_by <Type>}. */
class CallsTypeTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Order.java",
                "package p; class Order { int count; Ledger ledger;\n"
                        + " void place() {\n"
                        + "  ledger.post();\n"
                        + "  ledger.post();\n"
                        + " }\n"
                        + " void cancel() { ledger.undo(); } }");
        Fixtures.write(
                root,
                "src/main/java/p/Ledger.java",
                "package p; class Ledger { void post() {} void undo() {} }");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void typeListsWhatItsMethodsCallFolded(@TempDir Path root) throws Exception {
        String out = project(root).answer("calls Order");
        assertFalse(out.contains("Not found"), out);
        assertTrue(out.contains("Ledger.post() x2"), out);
        assertTrue(out.contains("Ledger.undo"), out);
    }

    @Test
    void methodStillWorks(@TempDir Path root) throws Exception {
        String out = project(root).answer("calls Order.cancel");
        assertTrue(out.contains("Ledger.undo"), out);
        assertFalse(out.contains("Ledger.post"), out);
    }

    @Test
    void fieldIsNotNotFound(@TempDir Path root) throws Exception {
        String out = project(root).answer("calls Order.count");
        assertFalse(out.contains("Not found"), out);
        assertTrue(out.contains("Order.count"), out);
    }

    @Test
    void missingIsNotFoundWithCloseNames(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        assertTrue(g.answer("calls Nope").startsWith("Not found: Nope"));
        assertTrue(g.answer("calls Ordr.x").startsWith("Not found"));
        String typo = g.answer("calls Ordr");
        assertTrue(typo.contains("did you mean") && typo.contains("  Order"), typo);
    }
}
