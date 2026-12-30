package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** {@code search} lists members by line and names a nested type with its outer ones. */
class SearchOrderTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Grammar.java",
                "package p;\n"
                        + "class Grammar {\n"
                        + "\n".repeat(14)
                        + "  int first;\n"
                        + "\n".repeat(90)
                        + "  int second;\n"
                        + "  record Call(String tool) { void run() {} }\n"
                        + "}\n");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void membersSortByLineAsANumber(@TempDir Path root) throws Exception {
        String out = FlatRows.of(project(root).answer("search Grammar.*"));
        int first = out.indexOf("p/Grammar.java:17  Grammar.first");
        int second = out.indexOf("p/Grammar.java:108  Grammar.second");
        assertTrue(first >= 0 && second > first, out);
    }

    @Test
    void aNestedTypeIsNamedWithItsOuterType(@TempDir Path root) throws Exception {
        String out = project(root).answer("search Call");
        assertTrue(out.contains("Grammar.Call (2 members)"), out);
        assertTrue(out.endsWith("members: search Grammar.Call.*\n"), out);
    }

    @Test
    void theNamedCallListsTheNestedMembers(@TempDir Path root) throws Exception {
        String out = project(root).answer("search Grammar.Call.*");
        assertTrue(out.contains("Grammar.Call.run()"), out);
        assertTrue(out.contains("Grammar.Call.tool"), out);
        assertFalse(out.contains("Grammar.Call.tool()"), out);
        assertFalse(out.contains("Grammar.first"), out);
        assertFalse(out.contains("members: search"), out);
    }
}
