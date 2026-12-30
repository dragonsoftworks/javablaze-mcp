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

    @Test
    void generatedLogBuilderAndModuleListenersAreFound(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Job.java",
                "package p;\n"
                        + "import java.util.List;\n"
                        + "@lombok.extern.slf4j.Slf4j\n"
                        + "@lombok.Builder\n"
                        + "class Job {\n"
                        + "  record Row(String id) {}\n"
                        + "  void run(List<Row> rows) { log.info(rows.getFirst().id()); }\n"
                        + "  String last(Page<Row> page) { return page.getContent().getLast().id(); }\n"
                        + "  @ApplicationModuleListener void on(Row changed) {}\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertTrue(g.answer("used_by Job.log").contains("Job.run("));
        assertTrue(g.answer("used_by Row.id").contains("Job.run("));
        assertTrue(g.answer("used_by Row.id").contains("Job.last("));
        assertTrue(g.answer("search JobBuilder").contains("Job.java:4  "));
        assertTrue(g.answer("entry_points listeners").contains("Job.on("));
    }
}
