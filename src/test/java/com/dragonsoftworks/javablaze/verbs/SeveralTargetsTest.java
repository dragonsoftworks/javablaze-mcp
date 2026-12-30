package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** A target list: comma-separated names for used_by and calls. */
class SeveralTargetsTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(root, "p/A.java", "package p; class A { void one() {} void two() {} }");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use {\n"
                        + "  void u(A a) { a.one(); a.two(); }\n"
                        + "  void v(Use u) { u.u(null); }\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void commasInsideParenthesesAnglesOrBracesDoNotSplit() {
        assertEquals(
                List.of("A.m(int, String)", "B.m(Map<String, List<X>>)", "GET /orders/{a,b}"),
                Grammar.splitTargets(
                        "A.m(int, String), B.m(Map<String, List<X>>), GET /orders/{a,b}"));
        assertEquals(List.of("A.m()"), Grammar.splitTargets("A.m()"));
    }

    @Test
    void oneNameStaysByteForByte(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String one = g.answer("used_by A.one");
        assertFalse(one.contains("=="), one);
        assertEquals(one, g.answer("used_by A.one"));
        assertFalse(one.endsWith("\n\n"), one);
    }

    @Test
    void severalNamesGetTheirOwnHeaderInOrderOnce(@TempDir Path root) throws Exception {
        String out = project(root).answer("used_by A.two, A.one, A.two");
        assertTrue(
                out.startsWith("== A.two\nused_by (1)\n")
                        && out.contains("\n== A.one\nused_by (1)\n"),
                out);
        assertEquals(1, out.split("== A.two", -1).length - 1, out);
        assertEquals(1, out.split("== A.one", -1).length - 1, out);
        assertTrue(out.indexOf("== A.two") < out.indexOf("== A.one"), out);
    }

    @Test
    void anUnknownNameDoesNotStopTheOthers(@TempDir Path root) throws Exception {
        String out = project(root).answer("used_by Nope, A.one");
        assertTrue(out.contains("== Nope\nNot found: Nope"), out);
        assertTrue(out.contains("== A.one\nused_by (1)"), out);
    }

    @Test
    void depthAndPageApplyToEachName(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String deep = g.answer("used_by A.one, A.two depth 3");
        assertTrue(deep.contains("[depth 2]"), deep);
        String page = g.answer("used_by A.one, A.two page 2");
        assertEquals(2, page.split("past the end", -1).length - 1, page);
    }

    @Test
    void moreThanTenNamesSaysSoAndAnswersTheFirstTen(@TempDir Path root) throws Exception {
        String out = tenOfTwelveMissing(root, "used_by");
        assertTrue(out.contains("== Missing10\n"), out);
        assertFalse(out.contains("== Missing11"), out);
        assertFalse(out.contains("== Missing12"), out);
    }

    @Test
    void callsTakesSeveralNamesToo(@TempDir Path root) throws Exception {
        String out = project(root).answer("calls A.one, A.two");
        assertTrue(out.contains("== A.one\ncalls (0)"), out);
        assertTrue(out.contains("== A.two\ncalls (0)"), out);
    }

    @Test
    void searchTakesSeveralPatternsToo(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String out = g.answer("search A.one, A.two, A.one");
        assertTrue(out.startsWith("== A.one\n"), out);
        assertTrue(out.contains("\n== A.two\nmembers (1)\n"), out);
        assertEquals(1, out.split("== A.one", -1).length - 1, out);
        assertEquals(1, out.split("== A.two", -1).length - 1, out);
        String one = g.answer("search A.one");
        assertFalse(one.contains("=="), one);
    }

    @Test
    void searchMoreThanTenPatternsSaysSoAndAnswersTheFirstTen(@TempDir Path root) throws Exception {
        String out = tenOfTwelveMissing(root, "search");
        assertFalse(out.contains("== Missing11"), out);
    }

    /** The answer to twelve names that do not exist: it says so and has ten parts. */
    private static String tenOfTwelveMissing(Path root, String verb) throws Exception {
        String names =
                IntStream.rangeClosed(1, 12)
                        .mapToObj(i -> "Missing" + i)
                        .collect(Collectors.joining(", "));
        String out = project(root).answer(verb + " " + names);
        assertTrue(
                out.startsWith("At most 10 targets; answering the first 10 of 12.\n"),
                out.lines().findFirst().orElse(out));
        assertEquals(10, out.lines().filter(l -> l.startsWith("== ")).count(), out);
        return out;
    }
}
