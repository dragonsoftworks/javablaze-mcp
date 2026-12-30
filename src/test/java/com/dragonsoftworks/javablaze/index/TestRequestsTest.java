package com.dragonsoftworks.javablaze.index;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.TestRequests.TestRequest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Which routes Java tests request, through framework calls, constants and helpers. */
class TestRequestsTest {

    @TempDir Path root;

    private void write(String rel, String text) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    private List<TestRequest> requests(Path dir) throws Exception {
        return new TestRequests(SourceIndex.build(dir, 2)).all();
    }

    private static List<String> rows(List<TestRequest> all) {
        return all.stream()
                .map(t ->
                        t.route().verb()
                                + " "
                                + t.route().path()
                                + " by "
                                + t.by().name
                                + ":"
                                + t.line())
                .toList();
    }

    private void controller() throws Exception {
        write(
                "src/main/java/shop/OrderController.java",
                """
                package shop;
                import org.springframework.web.bind.annotation.*;
                @RestController
                class OrderController {
                  @GetMapping("/api/orders") void list() {}
                  @GetMapping("/api/orders/new") void fresh() {}
                  @GetMapping("/api/orders/{id}") void one() {}
                  @PostMapping("/api/orders/{id}/ship") void ship() {}
                  @PutMapping("/api/orders/{id}") void put() {}
                }
                """);
    }

    private static final String ORDER_TEST =
            """
            package shop;
            import org.junit.jupiter.api.Test;
            import org.springframework.http.HttpMethod;
            import org.springframework.test.web.servlet.assertj.MockMvcTester;
            import org.springframework.test.web.servlet.MockMvc;
            import org.springframework.web.client.RestClient;
            import org.springframework.boot.test.web.client.TestRestTemplate;
            import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
            import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
            class OrderTest {
              MockMvcTester mvc;
              MockMvc plain;
              RestClient client;
              TestRestTemplate rest;
              @Test void testerLiteral() {
                mvc.get().uri("/api/orders");
              }
              @Test void testerMethod() {
                mvc.method(HttpMethod.PUT).uri(Paths.ORDERS + "/" + id + "?x=1");
              }
              @Test void mockMvcPerform() {
                plain.perform(post("/api/orders/" + id + "/ship"));
              }
              @Test void clientConstant() {
                client.post().uri(Paths.SHIP + id + "/ship");
              }
              @Test void templatePost() {
                rest.postForObject("http://" + host + Paths.ORDERS + "/" + id + "/ship", body);
              }
              @Test void templateExchange() {
                rest.exchange(Paths.ORDERS + "/" + id, HttpMethod.PUT, body, Void.class);
              }
              @Test void templateGet() {
                rest.getForEntity("http://localhost:8080/api/orders?page=2", String.class);
              }
              @Test void onlyUnknown() {
                mvc.get().uri("/" + id);
              }
            }
            """;

    @Test
    void frameworkCallsLiteralsConstantsConcatAndOrigins() throws Exception {
        controller();
        write(
                "src/test/java/shop/Paths.java",
                """
                package shop;
                class Paths {
                  static final String ORDERS = "/api/orders";
                  static final String SHIP = ORDERS + "/";
                }
                """);
        write("src/test/java/shop/OrderTest.java", ORDER_TEST);
        List<TestRequest> found = requests(root);
        assertEquals(
                List.of(
                        "GET /api/orders by testerLiteral:16",
                        "PUT /api/orders/{id} by testerMethod:19",
                        "POST /api/orders/{id}/ship by mockMvcPerform:22",
                        "POST /api/orders/{id}/ship by clientConstant:25",
                        "POST /api/orders/{id}/ship by templatePost:28",
                        "PUT /api/orders/{id} by templateExchange:31",
                        "GET /api/orders by templateGet:34"),
                rows(found));
    }

    @Test
    void noLiteralSegmentAndATieAndALiteralRouteGiveNothing() throws Exception {
        write(
                "src/main/java/shop/OtherController.java",
                """
                package shop;
                import org.springframework.web.bind.annotation.*;
                @RestController
                class OtherController {
                  @GetMapping("/api/literal") void literal() {}
                  @GetMapping("/api/tie/{a}") void tieA() {}
                  @GetMapping("/api/tie/{b}") void tieB() {}
                  @GetMapping("/{page}") void page() {}
                }
                """);
        write(
                "src/test/java/shop/OtherTest.java",
                """
                package shop;
                import org.junit.jupiter.api.Test;
                import org.springframework.test.web.servlet.assertj.MockMvcTester;
                class OtherTest {
                  MockMvcTester mvc;
                  @Test void literal() {
                    mvc.get().uri("/api/" + segment);
                  }
                  @Test void tie() {
                    mvc.get().uri("/api/tie/7");
                  }
                  @Test void alone() {
                    mvc.get().uri("/" + segment);
                  }
                }
                """);
        assertTrue(requests(root).isEmpty());
    }
}
