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
    void helpersGiveTheCallerAndKeepCompleteHelpers() throws Exception {
        controller();
        write(
                "src/test/java/shop/BaseTest.java",
                """
                package shop;
                import org.springframework.http.HttpMethod;
                import org.springframework.test.web.servlet.assertj.MockMvcTester;
                class BaseTest {
                  MockMvcTester mvc;
                  void send(HttpMethod method, String path) {
                    mvc.method(method).uri("/api" + path);
                  }
                  void complete() {
                    mvc.get().uri("/api/orders");
                  }
                }
                """);
        write(
                "src/test/java/shop/OrderTest.java",
                """
                package shop;
                import org.junit.jupiter.api.Test;
                import org.springframework.http.HttpMethod;
                class OrderTest extends BaseTest {
                  @Test void inheritedVerbAndPath() {
                    send(HttpMethod.POST, "/orders/" + id + "/ship");
                  }
                  @Test void completeHelper() {
                    complete();
                  }
                  @Test void throughFourHelpers() {
                    first("/orders/" + id);
                  }
                  @Test void throughFiveHelpers() {
                    extra("/orders/" + id);
                  }
                  void extra(String path) { first(path); }
                  void first(String path) { second(path); }
                  void second(String path) { third(path); }
                  void third(String path) { send(HttpMethod.PUT, path); }
                }
                """);
        List<TestRequest> found = requests(root);
        assertEquals(
                List.of(
                        "GET /api/orders by complete:10",
                        "POST /api/orders/{id}/ship by inheritedVerbAndPath:6",
                        "PUT /api/orders/{id} by throughFourHelpers:12"),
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

    @Test
    void constantsOfAnotherClassAndOfATestBaseResolve() throws Exception {
        controller();
        write(
                "src/test/java/shop/Api.java",
                """
                package shop;
                public class Api {
                  public static final String VERSION = "/v2";
                  public static final String ORDERS = "/api/orders";
                }
                """);
        write(
                "src/test/java/shop/Base.java",
                """
                package shop;
                import org.springframework.test.web.servlet.assertj.MockMvcTester;
                class Base {
                  static final String BASE = "/api/orders";
                  MockMvcTester mvc;
                  void get(String path) {
                    mvc.get().uri(BASE + path);
                  }
                }
                """);
        write(
                "src/test/java/shop/ApiTest.java",
                """
                package shop;
                import static shop.Api.ORDERS;
                import org.junit.jupiter.api.Test;
                class ApiTest extends Base {
                  @Test void imported() {
                    mvc.get().uri(ORDERS + "/new");
                  }
                  @Test void inherited() {
                    get("/" + id);
                  }
                }
                """);
        assertEquals(
                List.of("GET /api/orders/new by imported:6", "GET /api/orders/{id} by inherited:9"),
                rows(requests(root)));
    }

    @Test
    void editsThroughTheSnapshotStayRight() throws Exception {
        Path dir = root.toRealPath();
        write(
                "src/main/java/shop/OrderController.java",
                """
                package shop;
                import org.springframework.web.bind.annotation.*;
                @RestController
                class OrderController {
                  @GetMapping("/api/orders") void list() {}
                }
                """);
        write(
                "src/test/java/shop/OrderTest.java",
                """
                package shop;
                import org.junit.jupiter.api.Test;
                import org.springframework.test.web.servlet.assertj.MockMvcTester;
                class OrderTest {
                  MockMvcTester mvc;
                  @Test void loads() {
                    mvc.get().uri("/api/old");
                  }
                }
                """);
        SourceIndex index = SourceIndex.build(dir, 1);
        assertTrue(new TestRequests(index).all().isEmpty());

        write(
                "src/test/java/shop/OrderTest.java",
                """
                package shop;
                import org.junit.jupiter.api.Test;
                import org.springframework.test.web.servlet.assertj.MockMvcTester;
                class OrderTest {
                  MockMvcTester mvc;
                  @Test void loads() {
                    mvc.get().uri("/api/orders");
                  }
                }
                """);
        index = SourceIndex.update(dir, 1, index.snapshot());
        assertEquals(List.of("GET /api/orders by loads:7"), rows(new TestRequests(index).all()));

        write(
                "src/main/java/shop/OrderController.java",
                """
                package shop;
                import org.springframework.web.bind.annotation.*;
                @RestController
                class OrderController {
                  @GetMapping("/api/v2/orders") void list() {}
                }
                """);
        index = SourceIndex.update(dir, 1, index.snapshot());
        assertTrue(new TestRequests(index).all().isEmpty());
        assertEquals(
                rows(new TestRequests(SourceIndex.build(dir, 1)).all()),
                rows(new TestRequests(index).all()));
    }

    private void items() throws Exception {
        write(
                "src/main/java/shop/ItemController.java",
                """
                package shop;
                import org.springframework.web.bind.annotation.*;
                @RestController
                class ItemController {
                  @GetMapping("/items/{id}") void one() {}
                  @PostMapping("/items") void add() {}
                  @PutMapping("/items/{id}") void put() {}
                  @PatchMapping("/items/{id}") void patch() {}
                  @DeleteMapping("/items/{id}") void del() {}
                  @GetMapping("/api/items") void api() {}
                  @GetMapping("/v2/items") void v2() {}
                }
                """);
    }

    @Test
    void restAssuredCallsReachTheirRoutesWithTheBasePathOfTheClass() throws Exception {
        items();
        write(
                "src/test/java/shop/AssuredTest.java",
                """
                package shop;
                import static io.restassured.RestAssured.*;
                import io.restassured.RestAssured;
                import org.junit.jupiter.api.Test;
                class AssuredTest {
                  java.util.Map<String, String> map;
                  @Test void chain() { given().when().get("/items/{id}", 1); }
                  @Test void body() { given().body("x").post("/items"); }
                  @Test void bare() { get("/items/1"); }
                  @Test void qualified() { RestAssured.put("/items/1"); }
                  @Test void others() { when().patch("/items/1"); delete("http://localhost/items/1"); }
                  @Test void notARequest() { map.get("/items/1"); }
                  @Test void spec(io.restassured.specification.RequestSpecification spec) {
                    spec.get("/items/1");
                  }
                }
                """);
        write(
                "src/test/java/shop/BasedTest.java",
                """
                package shop;
                import static io.restassured.RestAssured.given;
                import io.restassured.RestAssured;
                import org.junit.jupiter.api.BeforeAll;
                import org.junit.jupiter.api.Test;
                class BasedTest {
                  static final String BASE = "/api";
                  @BeforeAll static void setUp() { RestAssured.basePath = BASE; }
                  @Test void fromTheClass() { given().get("/items"); }
                  @Test void fromTheChain() { given().basePath("/v2/").when().get("items"); }
                }
                """);
        write(
                "src/test/java/shop/PlainTest.java",
                """
                package shop;
                import org.junit.jupiter.api.Test;
                class PlainTest {
                  @Test void plain() { get("/items/1"); }
                }
                """);
        assertEquals(
                List.of(
                        "GET /items/{id} by chain:7",
                        "POST /items by body:8",
                        "GET /items/{id} by bare:9",
                        "PUT /items/{id} by qualified:10",
                        "DELETE /items/{id} by others:11",
                        "PATCH /items/{id} by others:11",
                        "GET /items/{id} by spec:14",
                        "GET /api/items by fromTheClass:9",
                        "GET /v2/items by fromTheChain:10"),
                rows(requests(root)));
    }

    @Test
    void templatePutDeleteAndPatchReachTheirRoutes() throws Exception {
        items();
        write(
                "src/test/java/shop/TemplateBase.java",
                """
                package shop;
                import org.springframework.boot.test.web.client.TestRestTemplate;
                class TemplateBase {
                  TestRestTemplate inherited;
                }
                """);
        write(
                "src/test/java/shop/TemplateTest.java",
                """
                package shop;
                import org.junit.jupiter.api.Test;
                import org.springframework.boot.test.web.client.TestRestTemplate;
                import org.springframework.web.client.RestTemplate;
                class TemplateTest extends TemplateBase {
                  TestRestTemplate rest;
                  java.util.Map<String, String> map;
                  @Test void put() { rest.put("/items/{id}", "x", 1); }
                  @Test void del() { inherited.delete("/items/{id}", 1); }
                  @Test void patch() { rest.patchForObject("/items/{id}", "x", String.class, 1); }
                  @Test void local(RestTemplate plain) { plain.delete("/items/1"); }
                  @Test void others() { map.put("/items/1", "x"); map.delete("/items/1"); }
                }
                """);
        assertEquals(
                List.of(
                        "PUT /items/{id} by put:8",
                        "DELETE /items/{id} by del:9",
                        "PATCH /items/{id} by patch:10",
                        "DELETE /items/{id} by local:11"),
                rows(requests(root)));
    }

    @Test
    void restAssuredFieldsBuildersWebTestClientLambdasAndMockMvcLocalsReachRoutes()
            throws Exception {
        write(
                "src/main/java/shop/ApiController.java",
                """
                package shop;
                import org.springframework.web.bind.annotation.*;
                @RestController
                class ApiController {
                  @GetMapping("/api/orders/search") void search() {}
                  @GetMapping("/api/v2/items") void items() {}
                  @GetMapping("/api/v2/items/{id}") void item() {}
                  @GetMapping("/api/ping/{id}") void ping() {}
                }
                """);
        write(
                "src/test/java/shop/ApiTest.java",
                """
                package shop;
                import io.restassured.RestAssured;
                import io.restassured.builder.RequestSpecBuilder;
                import io.restassured.specification.RequestSpecification;
                import org.junit.jupiter.api.Test;
                import org.springframework.test.web.reactive.server.WebTestClient;
                import org.springframework.test.web.servlet.MockMvc;
                import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
                class ApiTest {
                  RequestSpecification spec = RestAssured.given().basePath("/api/orders");
                  RequestSpecification built =
                      new RequestSpecBuilder().setBasePath("/api/v2/items").build();
                  WebTestClient webClient;
                  MockMvc mvc;
                  @Test void fieldSpec() { spec.when().get("/search"); }
                  @Test void builderSpec() { built.when().get(); }
                  @Test void webClientLambda() {
                    webClient.get().uri(b -> b.path("/api/v2/items/{id}").build(9));
                  }
                  @Test void mvcLocal() {
                    String url = "/api/ping/{id}";
                    mvc.perform(get(url, 2));
                  }
                }
                """);
        List<String> found = rows(requests(root));
        assertTrue(
                found.stream().anyMatch(r -> r.startsWith("GET /api/orders/search by fieldSpec:")),
                found.toString());
        assertTrue(
                found.stream().anyMatch(r -> r.startsWith("GET /api/v2/items by builderSpec:")),
                found.toString());
        assertTrue(
                found.stream()
                        .anyMatch(r -> r.startsWith("GET /api/v2/items/{id} by webClientLambda:")),
                found.toString());
        assertTrue(
                found.stream().anyMatch(r -> r.startsWith("GET /api/ping/{id} by mvcLocal:")),
                found.toString());
    }

    @Test
    void multipartRequestEntityRestAssuredFormsAndCatchAllRoutesAreRead() throws Exception {
        write(
                "src/main/java/shop/FormController.java",
                """
                package shop;
                import org.springframework.web.bind.annotation.*;
                @RestController
                class FormController {
                  @PostMapping("/api/items") void add() {}
                  @PostMapping("/api/items/{id}/photo") void photo() {}
                  @PutMapping("/api/items/{id}") void put() {}
                  @PatchMapping("/api/items/{id}") void patch() {}
                  @GetMapping("/api/items/{id}") void one() {}
                  @GetMapping("/search/**") void search() {}
                  @GetMapping("/files/{*path}") void files() {}
                }
                """);
        write(
                "src/test/java/shop/FormTest.java",
                """
                package shop;
                import io.restassured.RestAssured;
                import io.restassured.http.Method;
                import org.junit.jupiter.api.Test;
                import org.springframework.boot.test.web.client.TestRestTemplate;
                import org.springframework.http.HttpMethod;
                import org.springframework.http.RequestEntity;
                import org.springframework.test.web.servlet.MockMvc;
                import java.net.URI;
                import static io.restassured.RestAssured.given;
                import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
                import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
                import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
                class FormTest {
                  MockMvc mvc;
                  TestRestTemplate rest;
                  static final String ITEMS = "/api/items";
                  Object f;
                  @Test void mockMultipart() {
                    mvc.perform(multipart(ITEMS + "/{id}/photo", 1).file(f));
                  }
                  @Test void mockMultipartPut() {
                    mvc.perform(multipart(HttpMethod.PUT, "/api/items/1"));
                  }
                  @Test void mockRequest() {
                    mvc.perform(request(HttpMethod.PATCH, "/api/items/1"));
                  }
                  @Test void assuredRequestEnum() {
                    given().when().request(Method.GET, "/api/items/1");
                  }
                  @Test void assuredRequestString() {
                    RestAssured.given().when().request("PUT", "/api/items/1");
                  }
                  @Test void exchangeEntity() {
                    rest.exchange(RequestEntity.post("/api/items", 1).build(), String.class);
                  }
                  @Test void exchangeGet() {
                    rest.exchange(RequestEntity.get(URI.create("/api/items/1")).build(), String.class);
                  }
                  @Test void exchangeNew() {
                    rest.exchange(new RequestEntity<>(HttpMethod.GET, URI.create("/api/items/1")), String.class);
                  }
                  @Test void wildcardSearch() {
                    mvc.perform(get("/search/a/b"));
                  }
                  @Test void wildcardFiles() {
                    mvc.perform(get("/files/a/b"));
                  }
                }
                """);
        assertEquals(
                List.of(
                        "POST /api/items/{id}/photo by mockMultipart:20",
                        "PUT /api/items/{id} by mockMultipartPut:23",
                        "PATCH /api/items/{id} by mockRequest:26",
                        "GET /api/items/{id} by assuredRequestEnum:29",
                        "PUT /api/items/{id} by assuredRequestString:32",
                        "POST /api/items by exchangeEntity:35",
                        "GET /api/items/{id} by exchangeGet:38",
                        "GET /api/items/{id} by exchangeNew:41",
                        "GET /search/** by wildcardSearch:44",
                        "GET /files/{*path} by wildcardFiles:47"),
                rows(requests(root)));
    }
}
