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
        ends(ask(root, "used_by OrdersController.ship"), row);
        ends(ask(root, "used_by POST /api/orders/{id}/ship"), row);
        ends(ask(root, "used_by Orders.ship"), row);
        ends(ask(root, "source OrdersController.ship"), row);
        ends(ask(root, "used_by OrdersController.idle"), "tests (0)\n");
    }

    @Test
    void aLambdaRouteGivesItsTestsOnlyToWhatItHolds(@TempDir Path root) throws Exception {
        String row =
                "tests (1)\n  src/test/java/p/HttpTest.java:6  lists  [through GET /fn/orders]\n";
        ends(ask(root, "used_by GET /fn/orders"), row);
        ends(ask(root, "used_by Orders.list"), row);
        ends(ask(root, "used_by GET /fn/other"), "tests (0)\n");
    }
}
