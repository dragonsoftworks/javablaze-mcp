package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** Targets written as a path from the disk root or with a member behind the file. */
class WrittenTargetTest {

    private static final String[] VERBS = {"source ", "used_by ", "calls "};

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Order.java",
                "package p;\nclass Order {\n  void place() {}\n  void place(String s) {}\n}\n");
        Fixtures.write(
                root,
                "web/cart.ts",
                "@Component({templateUrl: './cart.html'})\nexport class Cart {\n  save() {}\n}\n");
        Fixtures.write(root, "web/cart.html", "<button (click)=\"save()\">x</button>\n");
        return new Grammar(SourceIndex.build(root, 2));
    }

    private static String answer(Grammar g, String question) {
        return FlatRows.of(g.answer(question));
    }

    @Test
    void aPathFromTheDiskRootOrWithADotIsThePathFromTheProject(@TempDir Path root)
            throws Exception {
        Grammar g = project(root);
        String[] paths = {
            "src/main/java/p/Order.java",
            "src/main/java/p/Order.java:3",
            "src/main/java/p/Order.java:1-30",
            "web/cart.ts",
            "web/cart.ts:1-2",
            "web/cart.html",
            "web/cart.html:1"
        };
        for (String path : paths) {
            String expected = answer(g, "source " + path);
            assertFalse(expected.startsWith("Not found"), path);
            assertEquals(expected, answer(g, "source " + root.resolve(path)), path);
            assertEquals(expected, answer(g, "source ./" + path), path);
        }
        String outside = root.resolveSibling("elsewhere") + "/src/main/java/p/Order.java";
        assertTrue(answer(g, "source " + outside).startsWith("Not found: " + outside));
    }

    @Test
    void aMemberBehindItsFileIsTheMemberOfTheTypeOfThatFile(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/q/Order.java",
                "package q;\nclass Order {\n  void place() {}\n}\n");
        Grammar g = project(root);
        String[][] written = {
            {"src/main/java/p/Order.java#place", "p.Order.place"},
            {"src/main/java/p/Order.java:place", "p.Order.place"},
            {"p/Order.java#place(String)", "p.Order.place(String)"},
            {"./src/main/java/q/Order.java:place()", "q.Order.place()"},
            {root.resolve("src/main/java/q/Order.java") + "#place", "q.Order.place"},
            {"web/cart.ts#save", "Cart.save"},
            {"cart.ts:save", "Cart.save"},
            {"web/cart.html#save", "Cart.save"}
        };
        for (String verb : VERBS) {
            for (String[] pair : written) {
                String out = answer(g, verb + pair[0]);
                assertFalse(out.startsWith("Not found"), verb + pair[0] + "\n" + out);
                assertEquals(answer(g, verb + pair[1]), out, verb + pair[0]);
            }
            String several = answer(g, verb + "Order.java#place");
            assertTrue(several.startsWith("Several files match Order.java:"), several);
        }
    }
}
