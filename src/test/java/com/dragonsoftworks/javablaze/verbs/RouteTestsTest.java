package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** Tests that reach code only through the address they request. */
class RouteTestsTest {

    private static String ask(Path root, String question) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Orders.java",
                "package p; public class Orders { public void ship() {} public void list() {} }");
        Fixtures.write(
                root,
                "src/main/java/p/OrdersController.java",
                """
                package p;
                import org.springframework.web.bind.annotation.*;
                @RestController
                class OrdersController {
                  private Orders orders;
                  @PostMapping("/api/orders/{id}/ship") void ship() { orders.ship(); }
                  @GetMapping("/api/orders/idle") void idle() {}
                }
                """);
        Fixtures.write(
                root,
                "src/main/java/p/Routes.java",
                """
                package p;
                import org.springframework.web.servlet.function.*;
                class Routes {
                  private Orders orders;
                  RouterFunction<ServerResponse> routes() {
                    return RouterFunctions.route()
                        .GET("/fn/orders", r -> { orders.list(); return null; })
                        .GET("/fn/other", r -> null)
                        .build();
                  }
                }
                """);
        Fixtures.write(
                root,
                "src/test/java/p/HttpTest.java",
                """
                package p;
                import org.junit.jupiter.api.Test;
                class HttpTest {
                  private MockMvcTester mvc;
                  @Test void ships() { post("7/ship"); }
                  @Test void lists() { mvc.get().uri("/fn/orders").exchange(); }
                  private void post(String step) {
                    mvc.post().uri("/api/orders/" + step).exchange();
                  }
                }
                """);
        return new Grammar(SourceIndex.build(root, 2)).answer(question);
    }

    private static void ends(String reply, String tests) {
        assertTrue(reply.endsWith(tests), reply);
    }

    @Test
    void aHandlerAndWhatItCallsHaveTheTestsThatRequestTheRoute(@TempDir Path root)
            throws Exception {
        String row =
                "tests (1)\n  src/test/java/p/HttpTest.java:5  ships"
                        + "  [through POST /api/orders/{id}/ship]\n";
        ends(ask(root, "tests OrdersController.ship"), row);
        ends(ask(root, "tests POST /api/orders/{id}/ship"), row);
        ends(ask(root, "tests Orders.ship"), row);
        ends(
                ask(root, "source OrdersController.ship"),
                "\ntests (1): ask `tests OrdersController.ship`\n");
        ends(ask(root, "tests OrdersController.idle"), "tests (0)\n");
    }

    @Test
    void aTestUrlBuiltByAHelperStillReachesTheRoute(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Items.java",
                "package p; public class Items { public void update() {} }");
        Fixtures.write(
                root,
                "src/main/java/p/ItemController.java",
                """
                package p;
                import org.springframework.web.bind.annotation.*;
                @RestController
                class ItemController {
                  @PutMapping("/api/items/{id}") void update() {}
                }
                """);
        Fixtures.write(
                root,
                "src/test/java/p/AbstractIntegrationTest.java",
                """
                package p;
                import org.springframework.boot.test.web.client.TestRestTemplate;
                abstract class AbstractIntegrationTest {
                  protected TestRestTemplate rest;
                  protected int port;
                  protected String url(String path) {
                    return "http://localhost:" + port + path;
                  }
                  protected String base() {
                    return "http://localhost:" + port + "/api/items";
                  }
                  protected static String createURLWithPort(String path) {
                    return "http://localhost:8080" + path;
                  }
                }
                """);
        Fixtures.write(
                root,
                "src/test/java/p/Urls.java",
                """
                package p;
                class Urls {
                  static String path(String id) { return "/api/items/" + id; }
                }
                """);
        Fixtures.write(
                root,
                "src/test/java/p/ItemTest.java",
                """
                package p;
                import org.junit.jupiter.api.Test;
                class ItemTest extends AbstractIntegrationTest {
                  @Test void inline() { rest.put("/api/items/1", null); }
                  @Test void fromHelper() { rest.put(url("/api/items/") + 1, null); }
                  @Test void fromBase() { rest.put(base() + "/1", null); }
                  @Test void fromStatic() { rest.put(createURLWithPort("/api/items/1"), null); }
                  @Test void fromOtherClass() { rest.put(Urls.path(1), null); }
                }
                """);
        String reply = new Grammar(SourceIndex.build(root, 2)).answer("tests PUT /api/items/{id}");
        ends(
                reply,
                "tests (1)\n  src/test/java/p/ItemTest.java:4  inline, +4"
                        + "  [through PUT /api/items/{id}]\n");
    }

    @Test
    void aLambdaRouteGivesItsTestsOnlyToWhatItHolds(@TempDir Path root) throws Exception {
        String row =
                "tests (1)\n  src/test/java/p/HttpTest.java:6  lists  [through GET /fn/orders]\n";
        ends(ask(root, "tests GET /fn/orders"), row);
        ends(ask(root, "tests Orders.list"), row);
        ends(ask(root, "tests GET /fn/other"), "tests (0)\n");
    }
}
