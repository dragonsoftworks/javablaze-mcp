package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** Names a reader understands: a nested member, {@code Type#member}, parameters with names. */
class LooseNamesTest {

    private static final String[] VERBS = {"source ", "used_by ", "calls "};

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Url.java",
                "package p;\n"
                        + "class Url {\n"
                        + "  static class Truth {\n"
                        + "    int depth;\n"
                        + "    void not() {}\n"
                        + "    class Deep { void deeper() {} void both() {} }\n"
                        + "  }\n"
                        + "  static class Lie { void both() {} void kept() {} void same() {} }\n"
                        + "  void same() {}\n"
                        + "  int kept;\n"
                        + "}");
        Fixtures.write(
                root,
                "src/main/java/p/Caller.java",
                "package p; class Caller { void run(Url.Truth t) { t.not(); } }");
        return new Grammar(SourceIndex.build(root, 2));
    }

    private static String answer(Grammar g, String question) {
        return FlatRows.of(g.answer(question));
    }

    @Test
    void aMemberOfANestedTypeIsFoundThroughTheOuterType(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        for (String verb : VERBS) {
            for (String name : new String[] {"not", "not()", "deeper", "depth"}) {
                String out = answer(g, verb + "Url." + name);
                assertFalse(out.startsWith("Not found"), verb + name + "\n" + out);
                assertTrue(out.contains("Truth"), verb + name + "\n" + out);
            }
            String both = answer(g, verb + "Url.both");
            assertTrue(both.contains("Lie.both") && both.contains("Deep.both"), both);
        }
    }

    @Test
    void theSameHoldsForATestType(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/test/java/p/UrlTest.java",
                "package p; class UrlTest { static class Truth { void not() {} int depth; } }");
        Grammar g = project(root);
        for (String verb : VERBS) {
            for (String name : new String[] {"not", "depth"}) {
                String out = answer(g, verb + "UrlTest." + name);
                assertFalse(out.startsWith("Not found"), verb + name + "\n" + out);
                assertTrue(out.contains("Truth"), verb + name + "\n" + out);
            }
        }
    }

    @Test
    void aHashBetweenTypeAndMemberReadsAsADot(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        for (String verb : VERBS) {
            for (String name : new String[] {"same", "same()", "kept", "not", "Truth#not()"}) {
                String hashed = name.startsWith("Truth") ? "Url." + name : "Url#" + name;
                String dotted = hashed.replace('#', '.');
                assertEquals(answer(g, verb + dotted), answer(g, verb + hashed), verb + hashed);
            }
        }
    }

    @Test
    void parameterNamesAreReadOver(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Paths.java",
                "package p; class Paths {\n"
                        + "  Paths(String s, int[] n) {}\n"
                        + "  void on(WebNode c) {}\n"
                        + "  void on(java.util.Map<String, Integer> m, String... rest) {}\n"
                        + "}\n"
                        + "class WebNode {}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String[][] written = {
            {"Paths.on(WebNode condition)", "Paths.on(WebNode)"},
            {"Paths#on(final WebNode condition)", "Paths.on(WebNode)"},
            {"Paths.on(@Nullable @A(x = \"a, b)\") final WebNode c)", "Paths.on(WebNode)"},
            {
                "Paths.on(Map<String, Integer> byName, String ... rest)",
                "Paths.on(Map<String, Integer>,String...)"
            },
            {"Paths(final String s, int n[])", "Paths(String,int[])"},
        };
        for (String verb : VERBS) {
            for (String[] pair : written) {
                String out = answer(g, verb + pair[0]);
                assertFalse(out.startsWith("Not found"), verb + pair[0] + "\n" + out);
                assertEquals(answer(g, verb + pair[1]), out, verb + pair[0]);
            }
        }
    }

    @Test
    void aMemberOfTheTypeItselfWins(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        for (String verb : VERBS) {
            for (String name : new String[] {"same", "kept"}) {
                String out = answer(g, verb + "Url." + name);
                assertFalse(out.startsWith("Not found"), out);
                assertFalse(out.contains("Lie."), out);
            }
        }
    }

    @Test
    void aParameterNamedLikeAnOptionIsAParameter(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Pager.java",
                "package p; class Pager { void at(int page) {} void to(int[] page, int depth) {}"
                        + " }");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        for (String verb : VERBS) {
            assertEquals(answer(g, verb + "Pager.at(int)"), answer(g, verb + "Pager.at(int page)"));
            assertEquals(
                    answer(g, verb + "Pager.to(int[],int)"),
                    answer(g, verb + "Pager.to(int[] page, int depth)"));
        }
        // the option outside the parentheses is still named as misread
        String left = answer(g, "source Pager.at(int page) page 2");
        assertTrue(left.contains("`page`"), left);
    }

    @Test
    void aGeneratedBuilderDoesNotAnswerForItsType(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Order.java",
                "package p; import lombok.Builder; @Builder class Order { int total; }");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertTrue(answer(g, "source Order.build").startsWith("Not found"));
    }

    @Test
    void aConstructorOfANestedTypeIsNotItsOuterTypes(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Body.java",
                "package p; interface Body { record Drawn(String html) {}"
                        + " class Blank { Blank() {} } }");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        for (String verb : VERBS) {
            for (String name : new String[] {"Body.<init>", "Body::new", "Body()"}) {
                String out = answer(g, verb + name);
                assertTrue(out.startsWith("Not found"), verb + name + "\n" + out);
            }
        }
    }
}
