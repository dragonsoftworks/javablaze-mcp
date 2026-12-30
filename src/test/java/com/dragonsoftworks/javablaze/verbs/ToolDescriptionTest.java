package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ToolDescriptionTest {
    @Test
    void everyVerbHasDescriptionWithExample() {
        for (Tool t : Tool.values()) {
            String d = t.description();
            assertTrue(d.length() > 40, t.word());
            assertTrue(d.contains("Example"), t.word() + " has no example");
            assertTrue(
                    d.contains("`" + t.word() + "`"), t.word() + " example does not name the verb");
        }
    }

    @Test
    void theHelpUsesTheEngineLimits() {
        String targets = "up to " + Grammar.TARGETS + " ";
        assertTrue(
                Tool.SEARCH.argumentHelp().contains(targets + "patterns"),
                Tool.SEARCH.argumentHelp());
        for (Tool t : new Tool[] {Tool.USED_BY, Tool.CALLS, Tool.SOURCE, Tool.TESTS}) {
            assertTrue(t.argumentHelp().contains(targets + "targets"), t.argumentHelp());
        }
        assertTrue(
                Tool.TESTS.description().contains(Tests.CLASSES + " a page"),
                Tool.TESTS.description());
        assertTrue(
                Tool.INSTRUCTIONS.contains(
                        "`used_by`, `calls`, `search`, `source` and `tests` take up to "
                                + Grammar.TARGETS
                                + " comma-separated targets"),
                Tool.INSTRUCTIONS);
        assertTrue(
                Tool.INSTRUCTIONS.contains(Reply.CAP + " rows (`tests` " + Tests.CLASSES + ")"),
                Tool.INSTRUCTIONS);
        assertTrue(
                Tool.PAGE_HELP.contains(
                        Reply.CAP + " rows of each section, " + Tests.CLASSES + " tests"),
                Tool.PAGE_HELP);
    }

    /** The schema is built as text: help with a quote or backslash would break the JSON. */
    @Test
    void everyArgumentIsExplainedInJsonSafeText() {
        for (Tool t : Tool.values()) {
            assertFalse(t.argumentHelp().isBlank(), t.word() + " argument has no help");
            assertTrue(t.takesDepth() == (t.depthHelp() != null), t.word());
            assertTrue(
                    !t.takesDepth() || t.depthHelp().contains("default"),
                    t.word() + " depth default");
            for (String help :
                    new String[] {
                        t.argumentHelp(), String.valueOf(t.depthHelp()), Tool.PAGE_HELP
                    }) {
                assertFalse(help.contains("\"") || help.contains("\\"), help);
            }
        }
    }
}
