package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** Constructor names: Type(A,B), Type(), nested Outer.Inner(A), and type arguments. */
class ConstructorTargetTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "p/LocalDate.java",
                "package p; public class LocalDate {}");
        Fixtures.write(
                root,
                "p/TranslationMonth.java",
                "package p; public class TranslationMonth {\n"
                        + "  public TranslationMonth(LocalDate date) {}\n"
                        + "}");
        Fixtures.write(
                root,
                "p/Outer.java",
                "package p; public class Outer {\n"
                        + "  public static class Inner { public Inner(LocalDate date) {} }\n"
                        + "  void Inner(int n) {}\n"
                        + "}");
        Fixtures.write(
                root,
                "p/Svc.java",
                "package p; import java.util.Collection;\n"
                        + "public class Svc {\n"
                        + "  public Svc(Collection<String> items) {}\n"
                        + "  void take(Collection<String> items) {}\n"
                        + "  void use(\n"
                        + "      java.util.Collection<String> c) { new Svc(c); take(c); }\n"
                        + "}");
        Fixtures.write(
                root,
                "p/Caller.java",
                "package p; class Caller { void m(Outer o) { o.Inner(1); } }");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void constructorAsTheTypeNameResolves(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String ctor = g.answer("used_by TranslationMonth(LocalDate)");
        assertFalse(ctor.contains("Not found"), ctor);
        assertTrue(ctor.contains("TranslationMonth.<init>(LocalDate)"), ctor);
        assertTrue(ctor.contains("used_by (0)"), ctor);
        assertTrue(g.answer("used_by TranslationMonth(LocalDate)").equals(ctor));
    }

    @Test
    void emptyParenthesesNameTheNoArgConstructor(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Empty.java",
                "package p; public class Empty { public Empty() {} }");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String out = g.answer("used_by Empty()");
        assertFalse(out.contains("Not found"), out);
        assertTrue(out.contains("Empty.<init>()"), out);
    }

    @Test
    void nestedTypeConstructorResolvesUnlessAMethodWins(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String nested = g.answer("calls Outer.Inner(LocalDate)");
        assertFalse(nested.contains("Not found"), nested);
        String method = g.answer("used_by Outer.Inner(int)");
        assertFalse(method.contains("<init>"), method);
        assertTrue(method.contains("p/Caller.java:1  Caller.m(Outer)"), method);
    }

    @Test
    void typeArgumentsInParametersAreIgnored(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String ctor = g.answer("calls Svc(Collection<String>)");
        assertFalse(ctor.contains("Not found"), ctor);
        assertTrue(ctor.contains("calls (0)"), ctor);
        String method = g.answer("used_by Svc.take(Collection<String>)");
        assertFalse(method.contains("Not found"), method);
        assertTrue(method.contains("p/Svc.java:6  Svc.use(Collection)"), method);
        assertTrue(g.answer("used_by Svc.take(Collection)").contains("p/Svc.java:6"), method);
    }
}
