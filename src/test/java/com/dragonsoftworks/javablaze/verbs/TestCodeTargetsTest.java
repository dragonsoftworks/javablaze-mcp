package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** used_by and calls on names only test code has. */
class TestCodeTargetsTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Rows.java",
                "package p; public class Rows { public void delete(String id) {} }");
        Fixtures.write(
                root,
                "src/test/java/p/Base.java",
                "package p; class Base {\n"
                        + "  static int LIMIT = 1;\n"
                        + "  Base() {}\n"
                        + "  void seed(String id) { new Rows().delete(id); }\n"
                        + "}");
        Fixtures.write(
                root,
                "src/test/java/p/RowsTest.java",
                "package p; class RowsTest extends Base {\n"
                        + "  void prepare() { seed(\"a\");\n    seed(\"b\"); }\n"
                        + "  void deletes() {\n"
                        + "    prepare();\n"
                        + "    int n = Base.LIMIT;\n"
                        + "  }\n"
                        + "  Object make() { return new Base(); }\n"
                        + "}");
        Fixtures.write(
                root,
                "src/test/java/p/OtherTest.java",
                "package p; class OtherTest {\n"
                        + "  void seed(String id) {}\n"
                        + "  void own() { seed(\"c\"); }\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void usedByAnswersForTestMethodsWithDepth(@TempDir Path root) throws Exception {
        String out = project(root).answer("used_by Base.seed depth 2");

        assertTrue(out.contains("RowsTest.prepare() x2  [test"), out);
        assertTrue(out.contains("RowsTest.deletes()  [depth 2; test]"), out);
        assertFalse(out.contains("OtherTest"), out);
    }

    @Test
    void usedByCountsInheritedTestMethodsOnlyOnTheNamedSubclass(@TempDir Path root)
            throws Exception {
        String out = project(root).answer("used_by RowsTest.seed");

        assertTrue(out.contains("RowsTest.prepare()"), out);
        assertFalse(out.contains("OtherTest"), out);
    }

    @Test
    void usedByAnswersForTestTypesFieldsAndConstructors(@TempDir Path root) throws Exception {
        Grammar grammar = project(root);

        String type = grammar.answer("used_by Base");
        assertTrue(type.contains("RowsTest  [test]"), type);
        String field = grammar.answer("used_by Base.LIMIT");
        assertTrue(field.contains("RowsTest.deletes()  [test]"), field);
        String constructor = grammar.answer("used_by Base()");
        assertTrue(constructor.contains("RowsTest.make()  [test]"), constructor);
    }

    @Test
    void aNameMainCodeHasIsNotAnsweredByTestCode(@TempDir Path root) throws Exception {
        String out = project(root).answer("used_by Rows.delete(int)");

        assertEquals("Not found", out.substring(0, 9), out);
    }

    @Test
    void callsAnswerForTestMethodsAndClassesInTestAndMainCode(@TempDir Path root) throws Exception {
        Grammar grammar = project(root);

        String method = grammar.answer("calls RowsTest.deletes");
        assertTrue(method.contains("RowsTest.prepare()"), method);
        assertTrue(method.contains("Rows.delete(String)"), method);
        String type = grammar.answer("calls Base");
        assertTrue(type.contains("Rows.delete(String)"), type);
    }
}
