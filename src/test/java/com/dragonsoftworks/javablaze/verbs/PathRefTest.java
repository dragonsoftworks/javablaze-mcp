package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** A web string literal equal to a route path is a tagged reference in {@code used_by}. */
class PathRefTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/shop/A.java",
                "package shop;\n"
                    + "import org.springframework.web.bind.annotation.*;\n"
                    + "@RestController @RequestMapping(\"/api/a\") public class A {\n"
                    + "  @GetMapping(\"/{id}\") public String get(@PathVariable Long id) { return"
                    + " \"\"; }\n"
                    + "  @GetMapping(\"/settings\") public String settings() { return \"\"; }\n"
                    + "  @PutMapping(\"/settings\") public void save() { }\n"
                    + "}\n");
        Fixtures.write(
                root,
                "src/main/java/shop/B.java",
                "package shop;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController public class B {\n"
                        + "  @GetMapping(\"/api/twin\") public String one() { return \"\"; }\n"
                        + "}\n"
                        + "@RestController class C {\n"
                        + "  @GetMapping(\"/api/twin\") public String two() { return \"\"; }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"react\": \"18.0.0\" } }");
        Fixtures.write(
                root,
                "web/src/reg.ts",
                "export const TABLE = [1, \"/api/a/settings\", \"/api/a/settings/more\"];\n"
                        + "const BASE = \"/api/twin\";\n"
                        + "use(\"/api/a/{id}\");\n"
                        + "const other = \"/api/a/settings\" + x;\n"
                        + "const BASE2 = \"/api/a\";\n"
                        + "use2(`${BASE2}/settings`);\n");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void anExactLiteralIsATaggedReferenceForEveryVerbOfThePath(@TempDir Path root)
            throws Exception {
        Grammar g = project(root);
        String got = g.answer("used_by GET /api/a/settings");
        assertTrue(got.contains("web/src/reg.ts:1  /api/a/settings  [path reference]"), got);
        assertTrue(g.answer("used_by PUT /api/a/settings").contains("[path reference]"));
    }

    @Test
    void aPrefixOrAnOwnerTieOrAnExpressionIsNoReference(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String got = g.answer("used_by GET /api/a/settings");
        assertFalse(got.contains("/more"), got);
        assertFalse(FlatRows.of(got).contains("reg.ts:4"), got);
        assertFalse(g.answer("used_by GET /api/twin").contains("reg.ts"));
    }

    @Test
    void aWildcardPathMatchesTheNormalisedRoute(@TempDir Path root) throws Exception {
        String got = project(root).answer("used_by GET /api/a/{id}");
        assertTrue(got.contains("web/src/reg.ts:3  /api/a/{id}  [path reference]"), got);
    }

    @Test
    void aTemplateIsAReferenceAndAScreenAddressIsNot(@TempDir Path root) throws Exception {
        project(root);
        Fixtures.write(
                root,
                "web/src/tpl.ts",
                "const at = (id: string) => `/api/a/${id}?full=1`;\n"
                        + "const link = { to: \"/api/a/settings\" };\n"
                        + "const conf = { \"x-y\": \"/other\", baseUrl: \"/api/a/settings\" };\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertTrue(g.answer("used_by GET /api/a/{id}").contains("web/src/tpl.ts:1"));
        String got = g.answer("used_by GET /api/a/settings");
        assertTrue(got.contains("web/src/tpl.ts:3"), got);
        assertFalse(FlatRows.of(got).contains("web/src/tpl.ts:2"), got);
    }

    @Test
    void aConfigObjectIsARequestWithTheVerbItStatesOrItsFunctionDefaultsTo(@TempDir Path root)
            throws Exception {
        project(root);
        Fixtures.write(
                root,
                "web/src/hooks.ts",
                "export function useQuery({ url }: { url: string }) {\n"
                        + "  return run(() => fetch(url, { method: \"GET\" }));\n"
                        + "}\n"
                        + "export function useSend({ url, method = \"POST\" }: Conf) {\n"
                        + "  return run(() => fetch(url, { method }));\n"
                        + "}\n");
        Fixtures.write(
                root,
                "web/src/page.ts",
                "import { useQuery, useSend } from './hooks';\n"
                        + "export function Page() {\n"
                        + "  useQuery({ url: \"/api/a/settings\" });\n"
                        + "  useSend({ url: \"/api/a/settings\", method: \"PUT\" });\n"
                        + "}\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String get = g.answer("used_by GET /api/a/settings");
        assertTrue(get.contains("web/src/page.ts:3"), get);
        assertFalse(FlatRows.of(get).contains("web/src/page.ts:4"), get);
        String put = g.answer("used_by PUT /api/a/settings");
        assertTrue(put.contains("web/src/page.ts:4"), put);
        assertFalse(FlatRows.of(put).contains("web/src/page.ts:3"), put);
    }
}
