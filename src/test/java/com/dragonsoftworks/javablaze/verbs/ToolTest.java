package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.util.Locale;

class ToolTest {

    @Test
    void helpIsBuiltFromTheTools() {
        String help = Help.text();
        assertTrue(help.startsWith("help — 8 tools\n"), help);
        assertTrue(help.contains("  search <pattern> [page N]"), help);
        assertTrue(help.contains("  node <target>\n") || help.endsWith("  node <target>"), help);
    }

    @Test
    void aCallParsesWithItsPageAndNoArgumentToolsTakeNone() {
        assertEquals(3, Grammar.Call.parse("callers A.b page 3").orElseThrow().page());
        assertTrue(Grammar.Call.parse("overview x").isEmpty());
        assertTrue(Grammar.Call.parse("callers").isEmpty());
        assertTrue(Grammar.Call.parse("frobnicate A").isEmpty());
        assertEquals("callers A.b page 2", new Grammar.Call(Tool.CALLERS, "A.b", 2).text());
    }

    @Test
    void theInstructionsMakeNoExactnessClaim() {
        assertFalse(Tool.INSTRUCTIONS.toLowerCase(Locale.ROOT).contains("exact facts"));
        assertTrue(Tool.INSTRUCTIONS.contains("Read as:"));
    }
}
