package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** {@code calls <web request>}: a request that joins one route, none, or a tie. */
class CallsRequestTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/shop/A.java",
                "package shop;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController @RequestMapping(\"/api/a\") public class A {\n"
                        + "  @GetMapping(\"/{id}\") public String get(@PathVariable Long id) { return \"\"; }\n"
                        + "  @GetMapping(\"/one\") public String one() { return \"\"; }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "src/main/java/shop/B.java",
                "package shop;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController @RequestMapping(\"/api/a\") public class B {\n"
                        + "  @GetMapping(\"/{name}\") public String get(@PathVariable String name) { return \"\"; }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"react\": \"18.0.0\" } }");
        Fixtures.write(
                root,
                "web/src/api.ts",
                "export async function load(id: number) {\n"
                        + "  await fetch(`/api/a/${id}`);\n"
                        + "  await fetch('/api/a/one');\n"
                        + "  await fetch('/api/nothing');\n"
                        + "}\n");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void aRequestThatMatchesNothingIsNotFound(@TempDir Path root) throws Exception {
        assertEquals(
                "Not found: GET /api/nothing", project(root).answer("calls GET /api/nothing"));
    }

    @Test
    void aTieBetweenTwoRoutesGivesNoEdge(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        assertTrue(g.answer("calls GET /api/a/{}").startsWith("Not found: GET /api/a/{}"));
        String one = g.answer("calls GET /api/a/one");
        assertTrue(one.contains("A.one"), one);
        assertFalse(one.contains("B.get"), one);
    }
}
