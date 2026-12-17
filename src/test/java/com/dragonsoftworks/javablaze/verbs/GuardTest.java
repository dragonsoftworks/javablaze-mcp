package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class GuardTest {

    @Test
    void aThrowingUnitIsAnUnknownRowAndCounted() {
        Guard guard = new Guard();
        String row =
                guard.unit(
                        "m",
                        () -> {
                            throw new IllegalStateException("boom");
                        });
        assertEquals("  unknown: m (analysis failed)\n", row);
        assertEquals("Found 1. Unknown: 1 unit(s) failed.", guard.close("Found 1."));
    }

    @Test
    void noFailureLeavesTheLineAlone() {
        assertEquals("Found 1.", new Guard().close("Found 1."));
    }

    @Test
    void pageFooterNamesWhatIsLeft() {
        Reply.Page p = Reply.Page.of(1, 150);
        assertEquals("  +50 more (offset 100)", p.footer(1));
        assertEquals("  page 3 is past the end (150 rows)", Reply.Page.of(3, 150).footer(3));
    }
}
