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

    @Test
    void searchQuotesRegexCharactersInThePattern(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/shop/Controller.java",
                "package shop;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController\n"
                        + "@RequestMapping(\"/orders\")\n"
                        + "public class Controller {\n"
                        + "  @GetMapping(\"/{id}\") String show() { return \"\"; }\n"
                        + "  @GetMapping(\"/a(b)\") String paren() { return \"\"; }\n"
                        + "  @GetMapping(\"/a[b]\") String bracket() { return \"\"; }\n"
                        + "}\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String id = g.answer("search /orders/{id}");
        assertFalse(id.startsWith("Not found"), id);
        assertTrue(id.contains("/orders/{id}"), id);
        String paren = g.answer("search /a(b)");
        assertFalse(paren.startsWith("Not found"), paren);
        assertTrue(paren.contains("/a(b)"), paren);
        String bracket = g.answer("search /a[b]");
        assertFalse(bracket.startsWith("Not found"), bracket);
        assertTrue(bracket.contains("/a[b]"), bracket);
    }
}
