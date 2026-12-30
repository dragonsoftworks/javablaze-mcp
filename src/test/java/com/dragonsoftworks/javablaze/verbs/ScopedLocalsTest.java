package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class ScopedLocalsTest {

    @Test
    void sameNameInSeparateScopesTypesEachByItsOwnDeclaration(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/A.java", "package p; public class A { public void go() {} }");
        Fixtures.write(root, "p/B.java", "package p; public class B { public void go() {} }");
        Fixtures.write(
                root,
                "p/U.java",
                "package p; import java.util.function.Consumer; class U {\n"
                        + "  void m(java.util.List<A> xs) {\n"
                        + "    A x = null;\n"
                        + "    x.go();\n"
                        + "    Consumer<B> c = (B y) -> { y.go(); };\n"
                        + "    { B z = null; z.go(); }\n"
                        + "    { A z = null; z.go(); }\n"
                        + "    try { } catch (RuntimeException e) { } \n"
                        + "  }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String a = g.answer("used_by A.go()");
        String b = g.answer("used_by B.go()");
        // one row per method: the first line and the count of lines
        assertTrue(FlatRows.of(a).contains("U.java:4  U.m(List) x2"), a);
        assertTrue(FlatRows.of(b).contains("U.java:5  U.m(List) x2"), b);
    }

    @Test
    void anonymousAndLocalClassesSeeCapturedLocalsBeforeOuterFields(@TempDir Path root)
            throws Exception {
        Fixtures.write(root, "p/Other.java", "package p; public class Other { void persist() {} }");
        Fixtures.write(root, "p/Repo.java", "package p; public class Repo { void persist() {} }");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use {\n"
                        + "  Other store;\n"
                        + "  void captured(Repo store) {\n"
                        + "    new Thread() {\n"
                        + "      public void run() { store.persist(); }\n"
                        + "    }.start();\n"
                        + "  }\n"
                        + "  void own(Repo store) {\n"
                        + "    class Local {\n"
                        + "      Other store;\n"
                        + "      void go() { store.persist(); }\n"
                        + "    }\n"
                        + "  }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String repo = g.answer("used_by Repo.persist");
        assertTrue(FlatRows.of(repo).contains("Use.java:5"), repo);
        String other = g.answer("used_by Other.persist");
        assertTrue(FlatRows.of(other).contains("Use.java:11"), other);
        assertFalse(FlatRows.of(other).contains("Use.java:5"), other);
        assertFalse(
                FlatRows.of(g.answer("used_by Other.store")).contains("Use.java:5"),
                "captured local");
    }

    @Test
    void patternVariablesEndWithTheirCaseAndTheLatestBeforeUseWins(@TempDir Path root)
            throws Exception {
        Fixtures.write(root, "p/Circle.java", "package p; public class Circle { void area() {} }");
        Fixtures.write(root, "p/Square.java", "package p; public class Square { void area() {} }");
        Fixtures.write(
                root,
                "p/U.java",
                "package p; class U {\n"
                        + "  void sw(Object o) {\n"
                        + "    switch (o) {\n"
                        + "      case Circle s -> s.area();\n"
                        + "      case Square s -> s.area();\n"
                        + "    }\n"
                        + "  }\n"
                        + "  void iff(Object o) {\n"
                        + "    if (o instanceof Circle s) { s.area(); }\n"
                        + "    if (o instanceof Square s) { s.area(); }\n"
                        + "  }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String circle = g.answer("used_by Circle.area()");
        assertTrue(FlatRows.of(circle).contains("U.java:4"), circle);
        assertTrue(FlatRows.of(circle).contains("U.java:9"), circle);
        String square = g.answer("used_by Square.area()");
        assertTrue(FlatRows.of(square).contains("U.java:5"), square);
        assertTrue(FlatRows.of(square).contains("U.java:10"), square);
    }

    @Test
    void lambdaParameterAndLaterLocalOfOneNameBothResolve(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/A.java", "package p; public class A { public void go() {} }");
        Fixtures.write(
                root,
                "p/U.java",
                "package p; class U {\n"
                        + "  void m(java.util.List<A> xs) {\n"
                        + "    xs.forEach((A it) -> it.go());\n"
                        + "    A it = null;\n"
                        + "    it.go();\n"
                        + "  }\n"
                        + "}");
        String a = new Grammar(SourceIndex.build(root, 2)).answer("used_by A.go()");
        assertTrue(FlatRows.of(a).contains("U.java:3  U.m(List) x2"), a);
    }
}
