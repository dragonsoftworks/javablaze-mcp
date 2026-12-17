package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

/** Paging: the slice of rows a page shows and the footer that says what is left. */
class ReplyTest {

    private static List<String> rows(int n) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add("row" + i);
        }
        return out;
    }

    private static String page(int rows, int page) {
        StringBuilder out = new StringBuilder();
        Reply.paged(out, rows(rows), page);
        return out.toString();
    }

    @Test
    void aShortListHasNoFooter() {
        assertEquals("row0\nrow1\n", page(2, 1));
        assertEquals("", page(0, 1));
    }

    @Test
    void aFullPageSaysWhatIsLeftAndTheNextPageContinues() {
        String first = page(Reply.CAP + 5, 1);
        assertEquals(Reply.CAP + 1, first.lines().count());
        assertEquals(
                "  +5 more (offset " + Reply.CAP + ")", first.lines().reduce((a, b) -> b).get());
        String second = page(Reply.CAP + 5, 2);
        assertEquals(
                "row"
                        + Reply.CAP
                        + "\nrow"
                        + (Reply.CAP + 1)
                        + "\nrow"
                        + (Reply.CAP + 2)
                        + "\nrow"
                        + (Reply.CAP + 3)
                        + "\nrow"
                        + (Reply.CAP + 4)
                        + "\n",
                second);
    }

    @Test
    void exactlyOnePageHasNoFooter() {
        assertNull(Reply.Page.of(1, Reply.CAP).footer(1));
    }

    @Test
    void aPageBeyondTheEndSaysSoAndShowsNoRows() {
        assertEquals("  page 4 is past the end (7 rows)\n", page(7, 4));
    }

    @Test
    void aPageBelowOneIsTheFirst() {
        assertEquals(Reply.Page.of(1, 3), Reply.Page.of(0, 3));
        assertEquals(Reply.Page.of(1, 3), Reply.Page.of(-2, 3));
    }

    @Test
    void foundCountsRows() {
        assertEquals("Found 3.", Reply.found(3));
    }
}
