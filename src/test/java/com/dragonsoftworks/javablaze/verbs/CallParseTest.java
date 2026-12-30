package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/** The call grammar: what a question text means, and what a malformed one answers. */
class CallParseTest {

    private static Grammar.Call parse(String text) {
        return Grammar.Call.parse(text).orElseThrow();
    }

    @Test
    void aToolWithATargetIsParsed() {
        Grammar.Call c = parse("  used_by Order.place(Order)  ");
        assertEquals(Tool.USED_BY, c.tool());
        assertEquals("Order.place(Order)", c.target());
        assertEquals(1, c.page());
    }

    @Test
    void aPageSuffixIsReadOnlyWhenItIsAPositiveNumber() {
        assertEquals(3, parse("used_by Order page 3").page());
        assertEquals("Order", parse("used_by Order page 3").target());
        assertEquals("Order page 0", parse("used_by Order page 0").target());
        assertEquals("Order page x", parse("used_by Order page x").target());
        assertEquals("Order page 12345678901", parse("used_by Order page 12345678901").target());
    }

    @Test
    void theTextWritesThePageOnlyWhenItIsNotTheFirst() {
        assertEquals("used_by Order page 2", parse("used_by Order page 2").text());
        assertEquals("used_by Order", parse("used_by Order page 1").text());
        assertEquals("entry_points", parse("entry_points").text());
        assertEquals("calls Order depth 2", parse("calls Order depth 2 page 1").text());
    }

    @Test
    void aToolWithTheWrongArgumentIsNoCall() {
        assertEquals(Optional.empty(), Grammar.Call.parse("used_by"));
        assertEquals(Optional.empty(), Grammar.Call.parse("search page 2"));
        assertEquals(Optional.empty(), Grammar.Call.parse("frobnicate Order"));
        assertEquals(Optional.empty(), Grammar.Call.parse(""));
    }

    @Test
    void entryPointsTakesAnOptionalFilter() {
        assertEquals("", parse("entry_points").target());
        assertEquals("orders", parse("entry_points orders").target());
    }

    @Test
    void aMalformedQuestionOrTargetIsAnAnswerNeverAThrow(@TempDir Path root) throws Exception {
        Fixtures.write(root, "Order.java", "class Order { void place() {} }");
        Grammar g = new Grammar(SourceIndex.build(root, 1));
        assertEquals("Unknown question: frobnicate x", g.answer("  frobnicate x "));
        assertEquals("Unknown question: used_by", g.answer("used_by"));
        assertEquals("Unknown question: brief A.b", g.answer("brief A.b"));
        assertTrue(g.answer("used_by Order.place(").startsWith("Not found"), "open paren");
        assertTrue(g.answer("used_by GET orders").startsWith("Not found"), "route without slash");
        assertTrue(g.answer("used_by Missing").startsWith("Not found"), "missing type");
        assertTrue(g.answer("used_by GET /missing").contains("Not found"), "missing route");
        assertEquals("used_by (0)\n", g.answer("used_by Order.place() page 9"), "late page");
    }

    @Test
    void aDepthOrPageThatCanNotBeReadIsSaidNotTakenAsAName(@TempDir Path root) throws Exception {
        Fixtures.write(root, "Order.java", "class Order { void place() {} }");
        Grammar g = new Grammar(SourceIndex.build(root, 1));
        String depth = "`depth` takes a whole number from 1: used_by <target> [depth N] [page N]";
        for (String bad : List.of("depth 0", "depth abc", "depth", "depth 2, Order")) {
            assertEquals(depth, g.answer("used_by Order " + bad), bad);
        }
        assertEquals(
                "`page` takes a whole number from 1: used_by <target> [depth N] [page N]",
                g.answer("used_by Order page -1"));
        assertEquals(
                "`page` takes a whole number from 1: search <pattern> [page N]",
                g.answer("search GET /orders page 0"));
        assertEquals("source takes no `page`.", g.answer("source Order page 2"));
        assertEquals("search takes no `depth`.", g.answer("search Order depth 2"));
        assertTrue(g.answer("search page").contains("Not found"), "a name spelled page");
        assertTrue(g.answer("used_by GET /orders page 2").startsWith("Not found"), "a route");
    }
}
