package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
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
    void moreThanTwentyNamesSaysSoAndAnswersTheFirstTwenty(@TempDir Path root) throws Exception {
        String out = twentyOfTwentyTwoMissing(root, "used_by");
        assertTrue(out.contains("== Missing20\n"), out);
        assertFalse(out.contains("== Missing21"), out);
        assertFalse(out.contains("== Missing22"), out);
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
    void searchMoreThanTwentyPatternsSaysSoAndAnswersTheFirstTwenty(@TempDir Path root)
            throws Exception {
        String out = twentyOfTwentyTwoMissing(root, "search");
        assertFalse(out.contains("== Missing21"), out);
    }

    /** The answer to twenty-two names that do not exist: it says so and has twenty parts. */
    private static String twentyOfTwentyTwoMissing(Path root, String verb) throws Exception {
        String names =
                IntStream.rangeClosed(1, 22)
                        .mapToObj(i -> "Missing" + i)
                        .collect(Collectors.joining(", "));
        String out = project(root).answer(verb + " " + names);
        assertTrue(
                out.startsWith("At most 20 targets; left out: Missing21, Missing22\n"),
                out.lines().findFirst().orElse(out));
        assertEquals(20, out.lines().filter(l -> l.startsWith("== ")).count(), out);
        return out;
    }

    @Test
    void aMemberListAnswersSourceAsTheNamesWrittenOut(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        assertEquals(g.answer("source A.one(), A.two"), g.answer("source A.{one(),two}"));
    }

    @Test
    void aMemberListAnswersTheOtherToolsAsTheNamesWrittenOut(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        for (String tool : List.of("used_by", "calls", "search")) {
            assertEquals(g.answer(tool + " A.one, A.two"), g.answer(tool + " A.{one,two}"), tool);
        }
    }

    @Test
    void aMemberListStandsInsideALongerList(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        assertEquals(g.answer("source A.one, A.two, Use.u"), g.answer("source A.{one,two}, Use.u"));
    }

    @Test
    void theMemberListSplitsByTheRulesOfATargetList() {
        assertEquals(
                List.of("A.m(int, String)", "A.n(Map<K, V>)", "A.o"),
                Grammar.splitTargets("A.{ m(int, String), n(Map<K, V>),, o }"));
    }

    @Test
    void theNamesOfAMemberListCountAfterItIsWrittenOut(@TempDir Path root) throws Exception {
        String members =
                IntStream.range(0, 21).mapToObj(i -> "m" + i).collect(Collectors.joining(","));
        String out = project(root).answer("used_by A.{" + members + ",m0}");
        assertTrue(out.startsWith("At most 20 targets; left out: A.m20\n"), out);
        assertTrue(out.contains("== A.m19\n"), out);
        assertFalse(out.contains("== A.m20"), out);
    }

    @Test
    void routesEmptyListsAndOpenBracesStayAsWritten() {
        assertEquals(
                List.of("A.one", "GET /files/x.{ext}", "A.{}", "A.{ , }", "A.{one, B.x"),
                Grammar.splitTargets("A.{one}, GET /files/x.{ext}, A.{}, A.{ , }, A.{one, B.x"));
    }

    @Test
    void aListOfOneAnswersAsThatNameWithoutAHeader(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String out = g.answer("used_by A.{one}");
        assertFalse(out.contains("=="), out);
        assertEquals(g.answer("used_by A.one"), out);
    }

    @Test
    void aNameOfAFieldAndAMethodHasNoEmptyHeader(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/B.java", "package p; class B { int n; int n() { return n; } }");
        String out = project(root).answer("used_by A.one, B.n");
        assertFalse(Pattern.compile("(?m)^== .*\n+== ").matcher(out).find(), out);
        assertEquals(1, out.split("(?m)^== B\\.n\n", -1).length - 1, out);
        assertEquals(1, out.split("(?m)^== B\\.n\\(\\)\n", -1).length - 1, out);
    }
}
