package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Optional;

/** The call grammar: what a question text means, and what a malformed one answers. */
class CallParseTest {

    private static Grammar.Call parse(String text) {
        return Grammar.Call.parse(text).orElseThrow();
    }

    @Test
    void aToolWithATargetIsParsed() {
        Grammar.Call c = parse("  callers Order.place(Order)  ");
        assertEquals(Tool.CALLERS, c.tool());
        assertEquals("Order.place(Order)", c.target());
        assertEquals(1, c.page());
    }

    @Test
    void aPageSuffixIsReadOnlyWhenItIsAPositiveNumber() {
        assertEquals(3, parse("callers Order page 3").page());
        assertEquals("Order", parse("callers Order page 3").target());
        assertEquals("Order page 0", parse("callers Order page 0").target());
        assertEquals("Order page x", parse("callers Order page x").target());
        assertEquals("Order page 12345678901", parse("callers Order page 12345678901").target());
    }

    @Test
    void theTextWritesThePageOnlyWhenItIsNotTheFirst() {
        assertEquals("callers Order page 2", parse("callers Order page 2").text());
        assertEquals("callers Order", parse("callers Order page 1").text());
        assertEquals("overview", parse("overview").text());
    }

    @Test
    void aToolWithTheWrongArgumentIsNoCall() {
        assertEquals(Optional.empty(), Grammar.Call.parse("callers"));
        assertEquals(Optional.empty(), Grammar.Call.parse("search page 2"));
        assertEquals(Optional.empty(), Grammar.Call.parse("overview Order"));
        assertEquals(Optional.empty(), Grammar.Call.parse("help me"));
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
        assertEquals("Unknown question: callers", g.answer("callers"));
        assertTrue(g.answer("callers Order.place(").startsWith("Not found"), "open paren");
        assertTrue(g.answer("callers GET orders").startsWith("Not found"), "route without slash");
        assertTrue(g.answer("callers Missing").startsWith("Not found"), "missing type");
        assertTrue(g.answer("node GET /missing").contains("Not found"), "missing route");
        assertTrue(g.answer("callers Order.place() page 9").contains("Order.place"), "late page");
        assertTrue(g.answer("help").contains("callers"), "help");
    }
}
