package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class ScopedLocalsTest {

    @Test
    void sameNameInSeparateScopesTypesEachByItsOwnDeclaration(@TempDir Path root)
            throws Exception {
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
        assertTrue(a.contains("U.java:4") && a.contains("U.java:7"), a);
        assertFalse(a.contains("U.java:5") || a.contains("U.java:6"), a);
        assertTrue(b.contains("U.java:5") && b.contains("U.java:6"), b);
        assertFalse(b.contains("U.java:4") || b.contains("U.java:7"), b);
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
        assertTrue(a.contains("U.java:3") && a.contains("U.java:5"), a);
    }
}
