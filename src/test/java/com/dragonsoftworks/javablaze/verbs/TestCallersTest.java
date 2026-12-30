package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class TestCallersTest {

    @Test
    void testCallsResolveThroughFixturesMocksAndLambdas(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Rows.java",
                "package p; public class Rows { public void delete(String id) {} }");
        Fixtures.write(
                root,
                "src/main/java/p/Other.java",
                "package p; public class Other { public void delete(String id) {} }");
        Fixtures.write(
                root,
                "src/test/java/p/World.java",
                "package p; class World { final Rows rows = new Rows();\n"
                        + "  interface Probe { void run(Rows r); }\n"
                        + "  void probe(Probe p) { p.run(rows); }\n"
                        + "}");
        Fixtures.write(
                root,
                "src/test/java/p/RowsTest.java",
                "package p; import static org.mockito.Mockito.*;\n"
                        + "class RowsTest { World world = new World(); Object context;\n"
                        + "  void field() { world.rows.delete(\"a\"); }\n"
                        + "  void verified(Rows rows) { verify(rows, never()).delete(\"a\"); }\n"
                        + "  void stubbed(Rows rows) { doThrow(new Error()).when(rows).delete(\"a\"); }\n"
                        + "  void lambda() { world.probe(r -> r.delete(\"a\")); }\n"
                        + "  void bean() { context.getBean(Rows.class).delete(\"a\"); }\n"
                        + "}");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("used_by Rows.delete");
        for (String caller : new String[] {"field", "verified", "stubbed", "lambda", "bean"}) {
            assertTrue(out.contains("RowsTest." + caller + "("), out);
        }
    }
}
