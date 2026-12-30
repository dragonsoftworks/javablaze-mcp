package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

/** Paging: the slice of rows a page shows and the footer that says what is left. */
class ReplyTest {

    private static List<Reply.Row> rows(int n) {
        List<Reply.Row> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add(new Reply.Row("f" + i, i, "row"));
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
        assertEquals("  f0:0  row\n  f1:1  row\n", page(2, 1));
        assertEquals("", page(0, 1));
    }

    @Test
    void aFullPageSaysWhatIsLeftAndTheNextPageContinues() {
        String first = page(Reply.CAP + 5, 1);
        assertEquals(Reply.CAP + 1, first.lines().count());
        assertEquals("  +5 more (page 2)", first.lines().reduce((a, b) -> b).orElseThrow());
        String second = page(Reply.CAP + 5, 2);
        assertEquals(5, second.lines().count());
        assertEquals("  f100:100  row", second.lines().findFirst().orElseThrow());
    }

    @Test
    void neighbouringRowsOfOneFileNameItOnce() {
        StringBuilder out = new StringBuilder();
        Reply.rows(
                out,
                List.of(
                        new Reply.Row("a/A.java", 1, "one"),
                        new Reply.Row("a/B.java", 3, "two"),
                        new Reply.Row("a/B.java", 7, "three  [test]"),
                        new Reply.Row("a/A.java", 9, "four")));
        assertEquals(
                """
                  a/A.java:1  one
                  a/B.java
                    :3  two
                    :7  three  [test]
                  a/A.java:9  four
                """,
                out.toString());
    }

    @Test
    void aPageThatStartsInsideAFileNamesItAgain() {
        List<Reply.Row> rows = new ArrayList<>();
        for (int i = 0; i < Reply.CAP + 2; i++) {
            rows.add(new Reply.Row("A.java", i, "r"));
        }
        StringBuilder out = new StringBuilder();
        Reply.paged(out, rows, 2);
        assertEquals("  A.java\n    :100  r\n    :101  r\n", out.toString());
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
}
