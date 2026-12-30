package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** One row per using method, with the count of lines it uses the target on. */
class FoldTest {

    @Test
    void aMethodCalledOnSeveralLinesIsOneRowWithItsCount(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/Tax.java", "package p; class Tax { int rate() { return 1; } }");
        Fixtures.write(
                root,
                "p/Bill.java",
                "package p; class Bill {\n"
                        + "  int total(Tax t) {\n"
                        + "    int a = t.rate();\n"
                        + "    return a + t.rate();\n"
                        + "  }\n"
                        + "  int once(Tax t) { return t.rate(); }\n"
                        + "}");
        String out =
                FlatRows.of(new Grammar(SourceIndex.build(root, 1)).answer("used_by Tax.rate()"));
        assertTrue(out.contains("Bill.java:3  Bill.total(Tax) x2"), out);
        assertEquals(2, out.lines().filter(l -> l.contains("Bill.java")).count(), out);
    }
}
