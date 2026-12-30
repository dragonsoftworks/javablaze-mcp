package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** Names from the index suggested after Not found, in a fixed tier order. */
class SuggestionsTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Order.java",
                "package p; class Order {\n"
                        + "  String status;\n"
                        + "  void place(int n) {}\n"
                        + "  void place(String s) {}\n"
                        + "}");
        Fixtures.write(
                root,
                "p/Invoice.java",
                "package p; class Invoice {\n"
                        + "  void place(int n) {}\n"
                        + "  void pay(long id) {}\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void sameMemberNameWithOtherParametersOrAnotherTypeComesFirst(@TempDir Path root) throws Exception {
        String out = project(root).answer("used_by Order.place(long)");
        assertTrue(out.startsWith("Not found: Order.place(long)\ndid you mean  "), out);
        assertTrue(out.contains("p/Order.java:3  Order.place(int)"), out);
        assertTrue(out.contains("p/Order.java:4  Order.place(String)"), out);
        assertTrue(out.contains("p/Invoice.java:2  Invoice.place(int)"), out);
        assertTrue(out.indexOf("Order.place") < out.indexOf("Invoice.place"), out);
    }

    @Test
    void sameTypeOrMemberIgnoringCaseComesNext(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String type = g.answer("calls order");
        assertTrue(type.contains("did you mean  p/Order.java:1  p.Order"), type);
        String member = g.answer("calls Order.PLACE");
        assertTrue(member.contains("did you mean  p/Order.java:3  Order.place(int)"), member);
    }

    @Test
    void editDistanceComesLast(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String out = g.answer("used_by Order.plce");
        assertTrue(out.contains("did you mean  p/Order.java:3  Order.place(int)"), out);
        String field = g.answer("used_by Order.stat");
        assertTrue(field.contains("did you mean  p/Order.java:2  Order.status"), field);
    }

    @Test
    void tierOrderIsFixedAndNoSuggestionAnswersTheMiss(@TempDir Path root) throws Exception {
        String out = project(root).answer("used_by Ordr.place(long)");
        assertTrue(out.startsWith("Not found: Ordr.place(long)\n"), out);
        assertFalse(out.contains("used_by ("), out);
        assertTrue(out.indexOf("Order.place") < out.indexOf("p.Order"), out);
        int rows = out.split("did you mean  ", -1).length - 1;
        assertTrue(rows > 0 && rows <= 5, out);
    }

    @Test
    void noSuggestionLeavesNotFoundsAsBefore(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        assertEquals("Not found: Nothing.zzzzz", g.answer("used_by Nothing.zzzzz"));
        assertEquals("Not found: Nothing.zzzzz", g.answer("calls Nothing.zzzzz"));
    }

    @Test
    void suggestionsHaveNoMoreThanFiveRows(@TempDir Path root) throws Exception {
        for (int i = 0; i < 7; i++) {
            Fixtures.write(
                    root,
                    "q/Close" + i + ".java",
                    "package q; class Close" + i + " { void run() {} }");
        }
        String out = new Grammar(SourceIndex.build(root, 2)).answer("calls Close");
        int rows = out.split("did you mean  ", -1).length - 1;
        assertTrue(rows > 0 && rows <= 5, out);
    }
}
