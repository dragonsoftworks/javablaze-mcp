package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** A search that shows a member count ends with the call that lists those members. */
class SearchMembersLineTest {

    @Test
    void theLineNamesTheFirstTypeWithACount(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/shop/Order.java",
                "package shop;\npublic class Order { int total; }\nclass Empty { }\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String got = g.answer("search Order");
        assertTrue(got.endsWith("members: search Order.*\n"), got);
        assertFalse(g.answer("search Empty").contains("members:"));
    }
}
