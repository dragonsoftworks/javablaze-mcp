package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** The configured context path joins web requests and test requests to the bare routes. */
class SpringContextPathTest {

    private static final String CONTROLLER =
            """
            package app;
            import org.springframework.web.bind.annotation.*;
            @RestController @RequestMapping("/orders")
            class OrderController {
                @GetMapping("/{id}") String get(@PathVariable Long id) { return ""; }
                @GetMapping String all() { return ""; }
            }
            """;

    private static Grammar shop(Path root, String config, String web) throws Exception {
        Fixtures.write(root, "src/main/java/app/OrderController.java", CONTROLLER);
        Fixtures.write(root, "src/main/resources/application.yml", config);
        Fixtures.write(root, "web/package.json", "{\"name\":\"w\"}");
        Fixtures.write(root, "web/orders.ts", web);
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void theSampleContextPathJoinsPrefixedWebCalls(@TempDir Path root) throws Exception {
        Grammar g =
                shop(
                        root,
                        "server:\n  servlet:\n    context-path: /shop\n",
                        "export const get = (id: number) => fetch(`/shop/orders/${id}`);\n"
                                + "export const all = () => fetch(\"/shop/orders\");\n");
        String get = FlatRows.of(g.answer("used_by GET /orders/{id}"));
        String all = FlatRows.of(g.answer("used_by GET /orders"));
        assertTrue(get.contains("web/orders.ts:1"), get);
        assertTrue(all.contains("web/orders.ts:2"), all);
        assertTrue(g.answer("unused").startsWith("unused (0)\n"), g.answer("unused"));
    }

    @Test
    void bareWebPathsStillMatch(@TempDir Path root) throws Exception {
        Grammar g =
                shop(
                        root,
                        "server:\n  servlet:\n    context-path: /shop\n",
                        "export const get = (id: number) => fetch(`/orders/${id}`);\n"
                                + "export const all = () => fetch(\"/orders\");\n");
        assertTrue(FlatRows.of(g.answer("used_by GET /orders/{id}")).contains("web/orders.ts:1"));
        assertTrue(FlatRows.of(g.answer("used_by GET /orders")).contains("web/orders.ts:2"));
    }

    @Test
    void propertiesPlaceholdersAndServletPathGiveTheModulePath(@TempDir Path root)
            throws Exception {
        Grammar g =
                shop(
                        root.resolve("placeholder"),
                        "server.servlet.context-path: ${app.context:/shop}\n",
                        "export const all = () => fetch(\"/shop/orders\");\n");
        assertTrue(FlatRows.of(g.answer("used_by GET /orders")).contains("web/orders.ts:1"));
        Grammar flux =
                shop(
                        root.resolve("flux"),
                        "spring.webflux.base-path: /flux\n",
                        "export const all = () => fetch(\"/flux/orders\");\n");
        assertTrue(FlatRows.of(flux.answer("used_by GET /orders")).contains("web/orders.ts:1"));
        Grammar servlet =
                shop(
                        root.resolve("servlet"),
                        "spring.mvc.servlet.path: /mvc\n",
                        "export const all = () => fetch(\"/mvc/orders\");\n");
        assertTrue(FlatRows.of(servlet.answer("used_by GET /orders")).contains("web/orders.ts:1"));
        Fixtures.write(root.resolve("props"), "src/main/java/app/OrderController.java", CONTROLLER);
        Fixtures.write(
                root.resolve("props"),
                "src/main/resources/application.properties",
                "server.servlet.context-path=/shop\n");
        Fixtures.write(root.resolve("props"), "web/package.json", "{\"name\":\"w\"}");
        Fixtures.write(
                root.resolve("props"),
                "web/orders.ts",
                "export const all = () => fetch(\"/shop/orders\");\n");
        Grammar props = new Grammar(SourceIndex.build(root.resolve("props"), 2));
        assertTrue(FlatRows.of(props.answer("used_by GET /orders")).contains("web/orders.ts:1"));
    }

    @Test
    void twoModulesWithDifferentContextPathsDoNotMix(@TempDir Path root) throws Exception {
        for (String m : new String[] {"a", "b"}) {
            Fixtures.write(
                    root,
                    m + "/src/main/java/app/OrderController.java",
                    CONTROLLER.replace("package app;", "package " + m + ";"));
            Fixtures.write(
                    root,
                    m + "/src/main/resources/application.properties",
                    "server.servlet.context-path=/" + m + "\n");
            Fixtures.write(root, m + "/web/package.json", "{\"name\":\"" + m + "\"}");
            Fixtures.write(
                    root,
                    m + "/web/orders.ts",
                    "export const all = () => fetch(\"/" + m + "/orders\");\n");
        }
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String a = FlatRows.of(g.answer("used_by " + "a.OrderController.all"));
        String b = FlatRows.of(g.answer("used_by " + "b.OrderController.all"));
        assertTrue(a.contains("a/web/orders.ts:1"), a);
        assertFalse(a.contains("b/web"), a);
        assertTrue(b.contains("b/web/orders.ts:1"), b);
        assertFalse(b.contains("a/web"), b);
    }

    @Test
    void javaTestsReachRoutesWithOrWithoutTheContextPath(@TempDir Path root) throws Exception {
        shop(
                root,
                "server:\n  servlet:\n    context-path: /shop\n",
                "export const all = () => fetch(\"/shop/orders\");\n");
        Fixtures.write(
                root,
                "src/test/java/app/OrderTest.java",
                """
                package app;
                import org.junit.jupiter.api.Test;
                import org.springframework.test.web.servlet.MockMvc;
                import org.springframework.boot.test.web.client.TestRestTemplate;
                import org.springframework.test.web.reactive.server.WebTestClient;
                import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
                class OrderTest {
                  MockMvc mvc;
                  TestRestTemplate rest;
                  WebTestClient web;
                  @Test void mockMvc() throws Exception {
                    mvc.perform(get("/orders"));
                  }
                  @Test void restTemplate() {
                    rest.getForEntity("/orders", String.class);
                  }
                  @Test void webClient() {
                    web.get().uri("/orders");
                  }
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String tests = FlatRows.of(g.answer("tests GET /orders"));
        assertTrue(tests.contains("OrderTest.java") && tests.contains("mockMvc, +2"), tests);
    }

    @Test
    void aValueThatNamesItselfEndsWithTheBarePath(@TempDir Path root) throws Exception {
        Grammar g =
                shop(
                        root,
                        "server.servlet.context-path: ${app.path}\napp.path: ${app.path}\n",
                        "export const all = () => fetch(\"/orders\");\n");
        assertTrue(FlatRows.of(g.answer("used_by GET /orders")).contains("web/orders.ts:1"));
    }

    @Test
    void aModuleWithItsOwnConfigTakesNoPathOfAnother(@TempDir Path root) throws Exception {
        Fixtures.write(root, "b/src/main/java/app/OrderController.java", CONTROLLER);
        Fixtures.write(root, "b/src/main/resources/application.yml", "app:\n  name: b\n");
        Fixtures.write(
                root,
                "a/src/main/resources/application.yml",
                "server:\n  servlet:\n    context-path: /shop\n");
        Fixtures.write(root, "web/package.json", "{\"name\":\"w\"}");
        Fixtures.write(
                root,
                "web/orders.ts",
                "export const other = () => fetch(\"/shop/orders\");\n"
                        + "export const all = () => fetch(\"/orders\");\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String all = FlatRows.of(g.answer("used_by GET /orders"));
        assertTrue(all.contains("web/orders.ts:2"), all);
        assertFalse(all.contains("web/orders.ts:1"), all);
    }
}
