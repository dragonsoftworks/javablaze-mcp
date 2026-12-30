package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** An xN row names its other lines in the tag bracket, at most five, then how many are left. */
class LinesTagTest {

    @Test
    void usedByRowNamesItsOtherLines(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/Tax.java", "package p; class Tax { int rate() { return 1; } }");
        Fixtures.write(
                root,
                "p/Bill.java",
                "package p; class Bill {\n"
                        + "  int total(Tax t) {\n"
                        + "    int a = t.rate();\n"
                        + "    return a + t.rate();\n"
                        + "  }\n"
                        + "}");
        String out = new Grammar(SourceIndex.build(root, 1)).answer("used_by Tax.rate()");
        assertTrue(out.contains("Bill.java:3  Bill.total(Tax) x2  [also :4]"), out);
    }

    @Test
    void callsRowNamesItsOtherLinesAndCountsLinesNotSites(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/Target.java", "package p; class Target { void hit() {} }");
        Fixtures.write(
                root,
                "p/Caller.java",
                "package p; class Caller {\n"
                        + "  void go(Target t) {\n"
                        + "    t.hit();\n"
                        + "    t.hit(); t.hit();\n"
                        + "    t.hit();\n"
                        + "  }\n"
                        + "  void once(Target t) { t.hit(); }\n"
                        + "}");
        String out = new Grammar(SourceIndex.build(root, 1)).answer("calls Caller.go");
        assertTrue(out.contains("Caller.java:3  Target.hit() x3  [also :4, :5]"), out);
        assertEquals(1, out.split("Target.hit\\(", -1).length - 1, out);
    }

    @Test
    void moreThanFiveOtherLinesShowFiveThenTheRest(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/Target.java", "package p; class Target { void hit() {} }");
        StringBuilder src = new StringBuilder("package p; class Caller {\n  void go(Target t) {\n");
        for (int i = 0; i < 8; i++) {
            src.append("    t.hit();\n");
        }
        src.append("  }\n}");
        Fixtures.write(root, "p/Caller.java", src.toString());
        String out = new Grammar(SourceIndex.build(root, 1)).answer("calls Caller.go");
        assertTrue(out.contains("x8"), out);
        assertTrue(out.contains("also :4, :5, :6, :7, :8, +2"), out);
    }

    @Test
    void depthAndAlsoShareTheBracket(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/Target.java", "package p; class Target { void hit() {} }");
        Fixtures.write(
                root,
                "p/A.java",
                "package p; class A {\n  void a(Target t) {\n    t.hit();\n    t.hit();\n  }\n}");
        Fixtures.write(
                root,
                "p/B.java",
                "package p; class B { A a; void b() { a.a(null); } }");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("used_by Target.hit depth 2");
        assertTrue(out.contains("A.java:3  A.a(Target) x2  [also :4]"), out);
        assertTrue(out.contains("B.java:1  B.b()  [depth 2]"), out);
        assertFalse(out.contains("also :4]  [depth"), out);
    }
}
