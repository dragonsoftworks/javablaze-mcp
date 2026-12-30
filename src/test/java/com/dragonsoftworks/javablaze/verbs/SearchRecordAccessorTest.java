package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** Record accessors nobody wrote are no search rows or counted members. */
class SearchRecordAccessorTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root, "p/Money.java", "package p;\nrecord Money(int amount, String currency) {}\n");
        return new Grammar(SourceIndex.build(root, 1));
    }

    @Test
    void recordMembersListTheComponentOnceAndNoAccessor(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String out = FlatRows.of(g.answer("search Money.*"));
        assertTrue(out.contains("p/Money.java:2  Money.amount\n"), out);
        assertTrue(out.contains("p/Money.java:2  Money.currency\n"), out);
        assertFalse(out.contains("Money.amount()"), out);
        assertFalse(out.contains("Money.currency()"), out);
        assertTrue(FlatRows.of(g.answer("search Money")).contains("Money (2 members)"));
        assertTrue(g.answer("search amount").contains("Money.amount"));
        assertFalse(g.answer("search amount").contains("Money.amount()"));
    }

    @Test
    void parenthesesAndOtherToolsStillReachTheAccessor(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        assertTrue(g.answer("search Money.amount()").startsWith("Not found: Money.amount()"));
        String source = g.answer("source Money.amount()");
        assertFalse(source.startsWith("Not found"), source);
        assertTrue(source.contains("int amount"), source);
    }
}
