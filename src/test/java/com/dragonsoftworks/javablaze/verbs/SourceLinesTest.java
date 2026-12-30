package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** The lines {@code source} shows of a declaration. */
class SourceLinesTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/shop/Item.java",
                "package shop;\npublic record Item(\n    String name,\n    int price) {}\n");
        Fixtures.write(
                root,
                "src/main/java/shop/Shelf.java",
                "package shop;\n"
                        + "public class Shelf {\n"
                        + "  int a;\n\n"
                        + "  // -- Reading --\n\n"
                        + "  // Counts all.\n"
                        + "  int count() { return 1; }\n"
                        + "}\n");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void aRecordComponentShowsItsLine(@TempDir Path root) throws Exception {
        String reply = project(root).answer("source Item.price");
        assertTrue(reply.contains("Item.java:4-4  Item.price\n4:     int price) {}"), reply);
    }

    @Test
    void aBannerSetApartIsNotShown(@TempDir Path root) throws Exception {
        String reply = project(root).answer("source Shelf.count");
        assertTrue(reply.contains("Shelf.java:7-8"), reply);
        assertFalse(reply.contains("Reading"), reply);
    }

    @Test
    void linesOfATypeAreLinesOfItsFile(@TempDir Path root) throws Exception {
        project(root);
        Fixtures.write(root, "web/shelf.ts", "export class WebShelf {\n  a = 1;\n}\n// end\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String path = "src/main/java/shop/Shelf.java:";
        assertEquals(g.answer("source " + path + "1-3"), g.answer("source Shelf:1-3"));
        assertEquals(g.answer("source " + path + "8"), g.answer("source shop.Shelf:8"));
        assertEquals(g.answer("source web/shelf.ts:1-4"), g.answer("source WebShelf:1-4"));
        assertTrue(g.answer("source Nothing:1-3").startsWith("Not found"));
    }
}
