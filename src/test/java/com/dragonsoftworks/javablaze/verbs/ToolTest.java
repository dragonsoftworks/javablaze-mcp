package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.util.Locale;

class ToolTest {

    @Test
    void aCallParsesWithItsDepthAndPage() {
        Grammar.Call c = Grammar.Call.parse("used_by A.b depth 2 page 3").orElseThrow();
        assertEquals(3, c.page());
        assertEquals(2, c.depth());
        assertEquals("A.b", c.target());
        assertTrue(Grammar.Call.parse("used_by").isEmpty());
        assertTrue(Grammar.Call.parse("frobnicate A").isEmpty());
        assertEquals(
                "used_by A.b depth 2 page 2", new Grammar.Call(Tool.USED_BY, "A.b", 2, 2).text());
    }

    @Test
    void searchAndEntryPointsTakeNoDepth() {
        assertEquals("A depth 2", Grammar.Call.parse("search A depth 2").orElseThrow().target());
        assertEquals(0, Grammar.Call.parse("entry_points depth 2").orElseThrow().depth());
    }

    @Test
    void theInstructionsMakeNoExactnessClaim() {
        assertFalse(Tool.INSTRUCTIONS.toLowerCase(Locale.ROOT).contains("exact facts"));
        assertFalse(Tool.INSTRUCTIONS.contains("Read as:"));
    }
}
