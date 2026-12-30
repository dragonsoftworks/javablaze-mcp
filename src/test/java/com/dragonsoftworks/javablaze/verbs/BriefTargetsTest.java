package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** The kinds of target a brief takes, and what it says of each. */
class BriefTargetsTest {

    private static final String SRC = "src/main/java/p/";

    @TempDir Path root;

    @BeforeEach
    void sources() throws Exception {
        Fixtures.write(
                root,
                SRC + "Point.java",
                "package p;\n\npublic record Point(int x, int y) {\n"
                        + "    static final int ZERO = 0;\n}\n\n"
                        + "@lombok.Getter\nclass Tag {\n    private String label;\n}\n");
        Fixtures.write(
                root,
                SRC + "Use.java",
                "package p;\n\nclass Use {\n    int run(Point p, Tag t) {\n"
                        + "        t.getLabel();\n        return p.x() + Point.ZERO;\n    }\n}\n");
        Fixtures.write(
                root,
                "src/test/java/p/PointTest.java",
                "package p;\n\nclass PointTest {\n    int seen;\n\n"
                        + "    @org.junit.jupiter.api.Test\n    void sums() {\n"
                        + "        helper(new Point(1, 2).x());\n    }\n\n"
                        + "    void helper(int n) {}\n}\n");
        Fixtures.write(
                root,
                SRC + "Big.java",
                "package p;\n\n"
                        + "public class Big {\n"
                        + "    /** How many. */\n"
                        + "    int count;\n\n"
                        + "    enum Kind { A, B }\n\n"
                        + "    void one() {\n"
                        + "        count++;\n"
                        + "    }\n\n"
                        + "    Object o = new Object() {\n"
                        + "        void inside() { one(); }\n"
                        + "    };\n"
                        + fillers("    void filler%d() {}\n"));
    }

    private static String fillers(String line) {
        return IntStream.range(0, 60).mapToObj(line::formatted).collect(Collectors.joining())
                + "}\n";
    }

    private Grammar.Briefed ask(String targets) throws Exception {
        return new Grammar(SourceIndex.build(root, 2)).brief("brief " + targets).orElseThrow();
    }

    private String brief(String targets) throws Exception {
        Grammar.Briefed r = ask(targets);
        assertFalse(r.failed(), r.text());
        return r.text();
    }

    private String problem(String targets) throws Exception {
        Grammar.Briefed r = ask(targets);
        assertTrue(r.failed(), r.text());
        return r.text();
    }

    @Test
    void aQuestionThatCannotBeAnsweredSaysWhy() throws Exception {
        for (String pkg : new String[] {"a", "b"}) {
            Fixtures.write(
                    root,
                    "src/main/java/" + pkg + "/Pair.java",
                    "package " + pkg + ";\nclass Pair {\n  int size;\n  Pair(int n) {}\n}\n");
        }
        String many =
                IntStream.range(0, 41).mapToObj(i -> "T" + i).collect(Collectors.joining(","));
        assertEquals("At most 40 targets; 41 were asked.\n", problem(many));
        assertEquals("brief needs at least one target.\n", problem(""));
        assertEquals(
                SRC + "Use.java has 8 lines\nNot found: " + SRC + "Nope.java\n",
                problem(SRC + "Use.java:900, " + SRC + "Nope.java"));
        assertEquals(
                "Pair.size names several types or files; ask for one by file:line:\n"
                        + "  src/main/java/a/Pair.java:3  Pair.size\n"
                        + "  src/main/java/b/Pair.java:3  Pair.size\n"
                        + "Pair(int) names several types or files; ask for one by file:line:\n"
                        + "  src/main/java/a/Pair.java:4  Pair.<init>(int)\n"
                        + "  src/main/java/b/Pair.java:4  Pair.<init>(int)\n",
                problem("Pair.size, Pair(int)"));
    }

    @Test
    void aGeneratedAccessorIsShownByWhatItReads() throws Exception {
        assertEquals(
                """
                brief: 3 targets, 3 code lines
                ## code
                src/main/java/p/Point.java:3-3  Point.x
                3: public record Point(int x, int y) {
                src/main/java/p/Point.java:9-9  Tag.label
                9:     private String label;
                src/main/java/p/Point.java:4-4  Point.ZERO
                4:     static final int ZERO = 0;
                ## used by
                Point.x (1)
                  src/main/java/p/Use.java:5  Use.run(Point,Tag) x2  [also :6]\
                  [uses Point.x, Tag.getLabel, Point.ZERO]
                ## tests
                  src/test/java/p/PointTest.java:7  sums
                """,
                brief("Point.x, Tag.getLabel, Point.ZERO"));
    }

    @Test
    void aFieldBringsTheLongTypeAroundItWithoutItself() throws Exception {
        for (String asked : new String[] {"Big.count", SRC + "Big.java:5"}) {
            String r = brief(asked);
            assertTrue(r.contains("## code\n" + SRC + "Big.java:4-5  Big.count\n"), r);
            assertTrue(r.contains(" (1)\n  " + SRC + "Big.java:10  Big.one()\n"), r);
            String around = r.substring(r.indexOf("## around"));
            assertTrue(around.contains(":9-11  one(): void") && around.contains("filler59"), r);
            assertFalse(around.contains("count"), r);
        }
        String inside = brief(SRC + "Big.java:14");
        assertTrue(inside.contains("## around\n  " + SRC + "Big.java\n    :3-76  Big\n"), inside);
    }

    @Test
    void whatTheAskedLinesShowIsNotInTheOutline() throws Exception {
        String r = brief(SRC + "Big.java:1-11, Big");
        assertTrue(r.contains("7:     enum Kind { A, B }\n"), r);
        String outline = r.substring(r.indexOf("  " + SRC + "Big.java\n"));
        assertTrue(outline.contains("o: Object") && outline.contains("filler0(): void"), r);
        assertFalse(
                outline.contains("Kind") || outline.contains("one()") || outline.contains("count"),
                r);
    }

    @Test
    void testCodeIsShownAlone() throws Exception {
        String test = "src/test/java/p/PointTest.java";
        assertEquals(
                "brief: 1 target, 4 code lines\n## code\n"
                        + test
                        + ":6-9  PointTest.sums()  [test]\n"
                        + "6:     @org.junit.jupiter.api.Test\n7:     void sums() {\n"
                        + "8:         helper(new Point(1, 2).x());\n9:     }\n",
                brief("PointTest.sums"));
        String type = brief(test + ":4, PointTest");
        assertTrue(type.startsWith("brief: 2 targets, 10 code lines\n"), type);
        assertFalse(type.contains("## used by") || type.contains("## tests"), type);
    }

    @Test
    void webDeclarationsAreTargetsToo() throws Exception {
        Fixtures.write(root, "web/package.json", "{\"name\":\"w\"}");
        Fixtures.write(
                root,
                "web/src/shop.ts",
                "export interface Item {\n  name: string;\n}\nexport class Shop {\n"
                        + "  open(i: Item): string { return i.name; }\n}\n"
                        + "export const LIMIT = 5;\n");
        Fixtures.write(
                root,
                "web/src/desk.ts",
                "import { Shop, LIMIT, Item } from './shop';\n"
                        + "export function serve(s: Shop, i: Item) {\n"
                        + "  if (LIMIT > 1) { s.open(i); }\n}\n");
        Fixtures.write(
                root,
                "web/src/long.ts",
                "export class Long {\n  go() {}\n" + fillers("  filler%d() {}\n"));
        String code =
                """
                ## code
                web/src/shop.ts:5-5  Shop.open
                5:   open(i: Item): string { return i.name; }
                """;
        String user = "  web/src/desk.ts:3  serve";
        assertEquals(
                "brief: 1 target, 1 code line\n"
                        + code
                        + "## used by\nweb/src/shop.ts:5 (1)\n"
                        + user
                        + "\n",
                brief("web/src/shop.ts:5"));
        assertEquals(
                "brief: 3 targets, 5 code lines\n"
                        + code
                        + "web/src/shop.ts:7-7  LIMIT\n7: export const LIMIT = 5;\n"
                        + "web/src/shop.ts:1-3  Item\n"
                        + "1: export interface Item {\n2:   name: string;\n3: }\n"
                        + "## used by\nShop.open (1)\n"
                        + user
                        + "  [uses Shop.open, LIMIT]\n",
                brief("Shop.open, LIMIT, web/src/shop.ts:1"));
        String both = brief("Long, Long.go");
        assertTrue(both.contains("2:   go() {}") && both.contains("method filler59()"), both);
        assertFalse(both.contains("method go()") || both.contains("## around"), both);
    }
}
