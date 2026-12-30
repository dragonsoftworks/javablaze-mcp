package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** Constructors nobody wrote in full: compact, implicit record and implicit class constructors. */
class RecordConstructorTest {

    @Test
    void compactRecordConstructorTakesTheComponentTypes(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Pair.java",
                "package p; record Pair(String a, String b) {\n" + "  Pair { }\n" + "}");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use {\n"
                        + "  void m() {\n"
                        + "    new Pair(\"x\", \"y\");\n"
                        + "  }\n"
                        + "  java.util.function.BiFunction<String, String, Pair> f = Pair::new;\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String bySig = FlatRows.of(g.answer("used_by Pair(String,String)"));
        assertTrue(bySig.contains("Use.java:3") && bySig.contains("Use.java:5"), bySig);
        String all = FlatRows.of(g.answer("used_by Pair.<init>"));
        assertTrue(all.contains("Use.java:3") && all.contains("Use.java:5"), all);
        String ref = FlatRows.of(g.answer("used_by Pair::new"));
        assertFalse(ref.contains("Not found"), ref);
        assertTrue(ref.contains("Use.java:3") && ref.contains("Use.java:5"), ref);
    }

    @Test
    void recordWithoutCanonicalConstructorStillHasOne(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Box.java",
                "package p; record Box(String label, int size) {\n"
                        + "  Box(String label) { this(label, 0); }\n"
                        + "}");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use {\n"
                        + "  void m() {\n"
                        + "    new Box(\"a\", 1);\n"
                        + "  }\n"
                        + "  void n() {\n"
                        + "    new Box(\"b\");\n"
                        + "  }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String canonical = FlatRows.of(g.answer("used_by Box(String,int)"));
        assertTrue(canonical.contains("Use.java:3"), canonical);
        assertFalse(canonical.contains("Use.java:6"), canonical);
        String other = FlatRows.of(g.answer("used_by Box(String)"));
        assertTrue(other.contains("Use.java:6"), other);
        assertFalse(other.contains("Use.java:3"), other);
        String all = FlatRows.of(g.answer("used_by Box.<init>"));
        assertTrue(all.contains("Use.java:3") && all.contains("Use.java:6"), all);
        String search = FlatRows.of(g.answer("search Box.<init>"));
        assertFalse(search.contains("Box.<init>(String,int)"), "implicit search row: " + search);
        assertTrue(search.contains("Box.<init>(String)"), search);
    }

    @Test
    void explicitCanonicalRecordAndSecondConstructorDoNotDuplicate(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root,
                "p/Point.java",
                "package p; record Point(int x, int y) {\n"
                        + "  Point(int x, int y) { this.x = x; this.y = y; }\n"
                        + "  Point(int x) { this(x, 0); }\n"
                        + "}");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use {\n"
                        + "  void m() {\n"
                        + "    new Point(1, 2);\n"
                        + "  }\n"
                        + "  void n() {\n"
                        + "    new Point(1);\n"
                        + "  }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String canonical = FlatRows.of(g.answer("used_by Point(int,int)"));
        assertTrue(canonical.contains("Use.java:3"), canonical);
        assertFalse(canonical.contains("Use.java:6"), canonical);
        String other = FlatRows.of(g.answer("used_by Point(int)"));
        assertTrue(other.contains("Use.java:6"), other);
        assertFalse(other.contains("Use.java:3"), other);
    }

    @Test
    void classWithoutConstructorGetsTheDefaultAtTheTypeLine(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/Plain.java", "package p;\n\nclass Plain {\n  int n;\n}");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use {\n"
                        + "  void m() {\n"
                        + "    new Plain();\n"
                        + "  }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String byName = FlatRows.of(g.answer("used_by Plain()"));
        assertTrue(byName.contains("Plain.<init>()") && byName.contains("p/Plain.java:3"), byName);
        assertTrue(byName.contains("Use.java:3"), byName);
        assertTrue(FlatRows.of(g.answer("used_by Plain.<init>")).contains("Use.java:3"));
        assertTrue(
                FlatRows.of(g.answer("search Plain.<init>")).startsWith("Not found"),
                "implicit search row");
    }

    @Test
    void classWithConstructorDoesNotGetASecondDefault(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/Made.java", "package p; class Made { Made(int n) {} }");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertTrue(FlatRows.of(g.answer("used_by Made()")).startsWith("Not found"));
        assertFalse(FlatRows.of(g.answer("used_by Made(int)")).startsWith("Not found"));
    }
}
