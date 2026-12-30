package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** A route path variable's regex is not part of its name. */
class RegexRouteTest {

    private static final String CONTROLLER =
            """
            package app;
            import org.springframework.web.bind.annotation.*;
            @RestController @RequestMapping("/api")
            class ThingController {
                @GetMapping("/things/{id:\\\\d+}") String thing(@PathVariable long id) { return ""; }
                @GetMapping("/files/{filename:.+}") String file(@PathVariable String filename) { return ""; }
                @GetMapping("/codes/{code:[a-z]{2}}") String code(@PathVariable String code) { return ""; }
                @GetMapping("/plain/{id}") String plain(@PathVariable long id) { return ""; }
            }
            """;

    private static Grammar sample(Path root) throws Exception {
        Fixtures.write(root, "src/main/java/app/ThingController.java", CONTROLLER);
        Fixtures.write(root, "web/package.json", "{\"name\":\"w\"}");
        Fixtures.write(
                root,
                "web/t.ts",
                """
                export const thing = (id: number) => fetch(`/api/things/${id}`);
                export const file = (n: string) => fetch(`/api/files/${n}`);
                export const code = (c: string) => fetch(`/api/codes/${c}`);
                export const plain = (id: number) => fetch(`/api/plain/${id}`);
                """);
        Fixtures.write(
                root,
                "src/test/java/app/ThingControllerTest.java",
                """
                package app;
                import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
                import org.junit.jupiter.api.Test;
                import org.springframework.test.web.servlet.MockMvc;
                class ThingControllerTest {
                    MockMvc mvc;
                    @Test void thing() throws Exception { mvc.perform(get("/api/things/{id}", 12)); }
                    @Test void file() throws Exception { mvc.perform(get("/api/files/{n}", "a.txt")); }
                    @Test void plain() throws Exception { mvc.perform(get("/api/plain/{id}", 12)); }
                    @Test void plainLiteral() throws Exception { mvc.perform(get("/api/plain/12")); }
                }
                """);
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void theSampleRegexRouteIsFoundByItsPlainTarget(@TempDir Path root) throws Exception {
        Grammar g = sample(root);
        String thing = FlatRows.of(g.answer("used_by GET /api/things/{id}"));
        assertTrue(thing.contains("ThingController.thing"), thing);
        assertTrue(thing.contains("web/t.ts:1"), thing);
        String file = FlatRows.of(g.answer("used_by GET /api/files/{filename}"));
        assertTrue(file.contains("ThingController.file"), file);
        assertTrue(file.contains("web/t.ts:2"), file);
        String code = FlatRows.of(g.answer("used_by GET /api/codes/{code}"));
        assertTrue(code.contains("ThingController.code"), code);
        assertTrue(code.contains("web/t.ts:3"), code);
        assertTrue(FlatRows.of(g.answer("tests GET /api/things/{id}")).contains("thing"));
    }

    @Test
    void exactTextWinsOverARegexRoute(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/app/ThingController.java",
                """
                package app;
                import org.springframework.web.bind.annotation.*;
                @RestController @RequestMapping("/api")
                class ThingController {
                    @GetMapping("/things/{id:\\\\d+}") String regex(@PathVariable long id) { return ""; }
                    @GetMapping("/things/{id}") String exact(@PathVariable long id) { return ""; }
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String out = FlatRows.of(g.answer("used_by GET /api/things/{id}"));
        assertTrue(out.contains("ThingController.exact"), out);
        assertFalse(out.contains("ThingController.regex"), out);
    }
}
