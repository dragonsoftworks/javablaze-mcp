package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** Static imports of types that share a simple name. */
class StaticImportTest {

    private static Grammar project(Path root, String imports) throws Exception {
        Fixtures.write(
                root,
                "n/a/Checks.java",
                "package n.a; public class Checks { public static void positive(int i) {}\n"
                        + "public static void same(int i) {} }");
        Fixtures.write(
                root,
                "n/b/Checks.java",
                "package n.b; public class Checks { public static void notBlank(String s) {}\n"
                        + "public static void same(String s) {} }");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p;\n"
                        + imports
                        + "@Entity class Use {\n"
                        + "  void go() { positive(1); notBlank(\"x\"); }\n"
                        + "  void ints() { same(1); }\n"
                        + "  void texts() { same(\"x\"); }\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    private static void assertBothUsed(Grammar g) {
        for (String[] e :
                new String[][] {
                    {"n.a.Checks.positive", "Use.go"},
                    {"n.b.Checks.notBlank", "Use.go"},
                    {"n.a.Checks.same", "Use.ints"},
                    {"n.b.Checks.same", "Use.texts"}
                }) {
            String users = g.answer("used_by " + e[0]);
            assertTrue(users.contains(e[1]), e[0] + "\n" + users);
        }
        String unused = g.answer("unused");
        assertTrue(!unused.contains("Checks"), unused);
    }

    @Test
    void onDemandImportsOfTwoTypesOfOneSimpleNameBothCount(@TempDir Path root) throws Exception {
        assertBothUsed(project(root, "import static n.a.Checks.*;\nimport static n.b.Checks.*;\n"));
    }

    @Test
    void singleImportsFromTwoTypesOfOneSimpleNameBothCount(@TempDir Path root) throws Exception {
        assertBothUsed(
                project(
                        root,
                        "import static n.a.Checks.positive;\n"
                                + "import static n.b.Checks.notBlank;\n"
                                + "import static n.a.Checks.same;\n"
                                + "import static n.b.Checks.same;\n"));
    }
}
