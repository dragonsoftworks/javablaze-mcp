package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** {@code calls}: the depth levels, the clamp, the fold and the paging of its rows. */
class CallsDepthPagingTest {

    private static final int MANY = 120;

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/A.java",
                "package p; class A { B b; void a() {\n b.b();\n b.b();\n } void idle() {} }");
        Fixtures.write(
                root, "src/main/java/p/B.java", "package p; class B { C c; void b() { c.c(); } }");
        Fixtures.write(
                root, "src/main/java/p/C.java", "package p; class C { D d; void c() { d.d(); } }");
        Fixtures.write(
                root, "src/main/java/p/D.java", "package p; class D { E e; void d() { e.e(); } }");
        Fixtures.write(root, "src/main/java/p/E.java", "package p; class E { void e() {} }");
        StringBuilder sink = new StringBuilder("package p; class Sink {");
        StringBuilder many = new StringBuilder("package p; class Many { Sink s; void go() {");
        for (int i = 0; i < MANY; i++) {
            sink.append(" void m").append(i).append("() {}");
            many.append(" s.m").append(i).append("();");
        }
        many.append("\n s.m0(); } }");
        Fixtures.write(root, "src/main/java/p/Sink.java", sink.append(" }").toString());
        Fixtures.write(root, "src/main/java/p/Many.java", many.toString());
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void depthZeroIsTheDefaultAndFoldsWithCountAndDepthTag(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String out = g.answer("calls A.a");
        assertTrue(out.contains("B.b() x2"), out);
        assertTrue(out.contains("C.c()") && out.contains("depth 2"), out);
        assertTrue(out.contains("D.d()") && out.contains("depth 3"), out);
        assertFalse(out.contains("E.e"), out);
        assertTrue(out.contains("calls (3)"), out);
        assertEquals(out, g.answer("calls A.a depth 3"));
    }

    @Test
    void depthOneListsOnlyDirectCalls(@TempDir Path root) throws Exception {
        String out = project(root).answer("calls A.a depth 1");
        assertTrue(out.contains("B.b() x2"), out);
        assertTrue(out.contains("calls (1)"), out);
        assertFalse(out.contains("C.c") || out.contains("depth 2"), out);
    }

    @Test
    void depthTwoStopsAtTheSecondLevel(@TempDir Path root) throws Exception {
        String out = project(root).answer("calls A.a depth 2");
        assertTrue(out.contains("C.c()") && out.contains("depth 2"), out);
        assertFalse(out.contains("D.d") || out.contains("depth 3"), out);
    }

    @Test
    void depthAboveTheMaximumIsClamped(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        assertEquals(g.answer("calls A.a depth 3"), g.answer("calls A.a depth 9"));
        assertFalse(g.answer("calls A.a depth 9").contains("E.e"));
    }

    @Test
    void aMethodThatCallsNothingSaysZero(@TempDir Path root) throws Exception {
        String out = project(root).answer("calls E.e");
        assertTrue(out.contains("calls (0)"), out);
        assertTrue(project(root).answer("calls A.idle").contains("calls (0)"));
    }

    @Test
    void firstPageHoldsAHundredRowsAndSaysWhatIsLeft(@TempDir Path root) throws Exception {
        String out = project(root).answer("calls Many.go");
        assertTrue(out.contains("calls (" + MANY + ")"), out);
        assertTrue(out.contains("+20 more (page 2)"), out);
        assertTrue(out.contains("Sink.m0() x2"), out);
        assertFalse(out.contains("Sink.m99"), out);
    }

    @Test
    void lastPageHoldsTheRest(@TempDir Path root) throws Exception {
        String out = project(root).answer("calls Many.go page 2");
        assertTrue(out.contains("Sink.m99"), out);
        assertFalse(out.contains("more (page"), out);
        assertFalse(out.contains("Sink.m0()"), out);
    }

    @Test
    void aPageBeyondTheEndSaysSo(@TempDir Path root) throws Exception {
        String out = project(root).answer("calls Many.go page 3");
        assertTrue(out.contains("page 3 is past the end (" + MANY + " rows)"), out);
        assertFalse(out.contains("Sink.m"), out);
    }

    @Test
    void aGuessedCallIsShownButNotWalkedOn(@TempDir Path root) throws Exception {
        Fixtures.write(
                root, "src/main/java/p/A.java", "package p; class A { void a() { mystery.b(); } }");
        Fixtures.write(
                root, "src/main/java/p/B.java", "package p; class B { C c; void b() { c.c(); } }");
        Fixtures.write(root, "src/main/java/p/C.java", "package p; class C { void c() {} }");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("calls A.a");
        assertTrue(out.contains("B.b()"), out);
        assertFalse(out.contains("C.c"), out);
        assertTrue(out.contains("calls (1)"), out);
    }

    @Test
    void callsAtDifferentDepthsAreNotFoldedTogether(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/A.java",
                "package p;\n"
                        + "class A {\n"
                        + "  B b;\n"
                        + "  T t;\n"
                        + "  void a() {\n"
                        + "    b.b();\n"
                        + "    t.t();\n"
                        + "  }\n"
                        + "}\n"
                        + "class B { T t; void b() { t.t(); } }\n"
                        + "class T { void t() {} }");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("calls A.a");
        assertFalse(out.contains("T.t() x2"), out);
        assertTrue(out.contains("depth 2"), out);
        assertTrue(out.contains("calls (3)"), out);
    }
}
