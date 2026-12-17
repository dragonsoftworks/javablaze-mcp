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

    @Test
    void theAgentManualIsFrozen() {
        assertEquals(
                "Find a Java type, member, route or config key when you do not know its exact name. `*` any run, `?` one character, case-blind. Each row is `file:line`: read those lines. Examples: `search(\"Order*Service\")`, `search(\"POST /orders\")`.",
                Tool.SEARCH.description());
        assertEquals(
                "Before you change something: who uses it. Takes a method, type, route or config key. Each row is the method that uses it, with its line; tests that reach it are tagged `[test]`. `depth N` (1 to 5) follows the users of the users up to routes and listeners: the impact of the change. Examples: `used_by(\"Order.total\")`, `used_by(\"Order.total\", depth 3)`.",
                Tool.USED_BY.description());
        assertEquals(
                "How something works: what a method or route calls, three levels deep, down to the repository. A route starts at its handler; an interface method lists its implementations. `depth N` (1 to 3). Examples: `calls(\"Order.place()\")`, `calls(\"POST /orders\")`.",
                Tool.CALLS.description());
        assertEquals(
                "Where the application starts: routes, listeners, scheduled jobs. Start here in an unfamiliar repo. An optional word filters the rows; a group name (`routes`, `listeners`, `scheduled`, `ui routes`) shows that whole group. Example: `entry_points()`.",
                Tool.ENTRY_POINTS.description());
        assertEquals(
                "Facts about this Java codebase, read from its source without a build. Name a thing by its name (`Order`, `Order.total`, `Order.place()`, `GET /orders/{id}`). Rows are `file:line`: read only those lines. A row with no tag is a typed match. A missing row means not found by name, not proof there is none; use grep for string literals and non-Java files.",
                Tool.INSTRUCTIONS);
    }
}
