package com.dragonsoftworks.javablaze.index;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.TestRequests.TestRequest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** The request calls each test library writes and the shapes they take. */
class TestRequestRulesTest {

    private static final String ORDERCONTROLLER =
            """
            package shop;
            import org.springframework.web.bind.annotation.*;
            @RestController
            class OrderController {
              @GetMapping("/api/orders") void list() {}
              @GetMapping("/api/orders/{id}") void one() {}
              @PostMapping("/api/orders") void create() {}
              @PutMapping("/api/orders/{id}") void put() {}
              @DeleteMapping("/api/orders/{id}") void del() {}
              @GetMapping("/orders") void withoutPrefix() {}
            }
            """;

    private static final String MOCKTEST =
            """
            package shop;
            import org.junit.jupiter.api.Test;
            import org.springframework.http.HttpMethod;
            import org.springframework.http.RequestEntity;
            import org.springframework.test.web.servlet.MockMvc;
            import org.springframework.test.web.servlet.assertj.MockMvcTester;
            import org.springframework.web.client.RestTemplate;
            import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
            import java.net.URI;
            class MockTest {
              MockMvcTester mvc;
              MockMvc plain;
              RestTemplate rest;
              Object request;
              Holder holder;
              String fieldCall = mvc.get().uri("/api/orders").toString();
              @Test void emptyPerform() {
                plain.perform();
                plain.perform(request);
              }
              @Test void emptyCalls() {
                plain.perform(get());
                plain.perform(multipart());
                plain.perform(request(HttpMethod.POST));
                plain.perform(build());
              }
              @Test void multipartDefault() {
                plain.perform(multipart("/api/orders"));
              }
              @Test void multipartVerb() {
                plain.perform(multipart(HttpMethod.PUT, "/api/orders/{id}"));
              }
              @Test void requestBuilder() {
                plain.perform(request(HttpMethod.POST, "/api/orders"));
              }
              @Test void chainedBuilder() {
                plain.perform(get("/api/orders").param("a", "b"));
              }
              @Test void exchangeShapes() {
                rest.exchange();
                rest.exchange("/api/orders");
                rest.exchange("/api/orders", "NOPE", null, Void.class);
                rest.exchange(RequestEntity.get("/api/orders").build(), Void.class);
                rest.exchange(RequestEntity.post(URI.create("/api/orders")).build(), Void.class);
                rest.exchange(
                    RequestEntity.method(HttpMethod.PUT, URI.create("/api/orders/{id}")).build(),
                    Void.class);
                rest.exchange(RequestEntity.method(HttpMethod.PUT).build(), Void.class);
                rest.exchange(RequestEntity.get().build(), Void.class);
                rest.exchange(
                    new RequestEntity(HttpMethod.DELETE, URI.create("/api/orders/{id}")),
                    Void.class);
                rest.exchange(new RequestEntity("/api/orders"), Void.class);
                rest.exchange(new Other(HttpMethod.POST, "/api/orders"), Void.class);
                rest.exchange(Foo.build("/api/orders"), Void.class);
                rest.exchange(RequestEntity.get("/api/orders").build, Void.class);
                rest.exchange(
                    org.springframework.http.RequestEntity.get("/api/orders").build(),
                    Void.class);
              }
              @Test void fakeNames() {
                holder.uri();
                holder.uri("/api/orders");
                holder.perform();
                holder.getForObject();
                holder.postForObject();
                holder.patchForObject();
                holder.put();
                holder.delete();
                rest.exchange();
              }
              @Test void moreEntityShapes() {
                rest.exchange(build("/api/orders"), Void.class);
                rest.exchange(get("/api/orders"), Void.class);
                rest.exchange(Foo.get("/api/orders"), Void.class);
                rest.exchange(Foo.method("/api/orders"), Void.class);
                rest.exchange(org.example.Other.get("/api/orders"), Void.class);
                rest.exchange(new RequestEntity("/api/orders", HttpMethod.POST), Void.class);
                rest.exchange(RequestEntity.get(create("/api/orders")).build(), Void.class);
                rest.exchange(RequestEntity.get(Foo.path("/api/orders")).build(), Void.class);
                rest.exchange(RequestEntity.get(Other.create("/api/orders")).build(), Void.class);
                rest.exchange(RequestEntity.get(URI.create()).build(), Void.class);
                mvc.method().uri("/api/orders");
              }
            }
            """;

    private static final String HOLDER =
            """
            package shop;
            class Holder {
              Holder uri() { return this; }
              Holder uri(String path) { return this; }
              void perform() {}
              void getForObject() {}
              void postForObject() {}
              void patchForObject() {}
              void put() {}
              void delete() {}
            }
            class Other {
              Other(HttpMethod method, String path) {}
            }
            class Foo {
              static Object build(String path) { return null; }
              static Object get(String path) { return null; }
              static Object method(String path) { return null; }
              static Object path(String path) { return null; }
            }
            """;

    private static final String ASSUREDTEST =
            """
            package shop;
            import static io.restassured.RestAssured.*;
            import io.restassured.RestAssured;
            import io.restassured.specification.RequestSpecification;
            import org.junit.jupiter.api.Test;
            class AssuredTest {
              String unknownPath;
              Object someOther;
              void get(String path) {}
              @Test void noBase() {
                get("/api/orders");
                given().get("/api/orders");
                given().cookie("a").get("/api/orders");
                RestAssured.get("/api/orders");
              }
              @Test void noArgVerb() { given().get(); }
              @Test void chainBase() {
                given().basePath("/api").get("/orders");
                given().basePath("/").get("/api/orders");
              }
              @Test void fullUrlKeepsOrigin() {
                given().basePath("/api").get("https://example.com/api/orders");
                given().basePath("/api").get(unknownPath);
              }
              @Test void noArgBasePath() {
                given().basePath().get("/api/orders");
              }
              @Test void requests() {
                request("POST", "/api/orders");
                request("GET");
                request();
              }
              @Test void helperWins() {
                get("/api/orders");
              }
              @Test void oddChains() {
                unknown().get("/api/orders");
                someOther.get("/api/orders");
                mvc.method().uri("/api/orders");
              }
              @Test void localBase() {
                RequestSpecification req = given().basePath("/api");
                req.get("/orders");
              }
            }
            """;

    private static final String PLAINTEST =
            """
            package shop;
            import org.junit.jupiter.api.Test;
            class PlainTest {
              @Test void plain() {
                get("/api/orders");
                request("POST", "/api/orders");
              }
            }
            """;

    private static final String SINGLEIMPORTTEST =
            """
            package shop;
            import static io.restassured.RestAssured.given;
            import org.junit.jupiter.api.Test;
            class SingleImportTest {
              @Test void bare() { get("/api/orders"); }
              @Test void given() { given().get("/api/orders"); }
            }
            """;

    private static final String CLASSBASETEST =
            """
            package shop;
            import static io.restassured.RestAssured.*;
            import io.restassured.RestAssured;
            import org.junit.jupiter.api.Test;
            class ClassBaseTest {
              static final String BASE = "/api";
              @Test void setUp() { RestAssured.basePath = BASE; }
              @Test void fromClass() { get("/orders"); }
              @Test void overlined() { get("/api/orders"); }
            }
            """;

    private static final String FIELDBASETEST =
            """
            package shop;
            import static io.restassured.RestAssured.given;
            import io.restassured.specification.RequestSpecification;
            import org.junit.jupiter.api.Test;
            class FieldBaseTest {
              RequestSpecification spec = given().basePath("/api");
              @Test void fieldBase() { this.spec.get("/orders"); }
            }
            """;

    @TempDir Path root;

    private void write(String rel, String text) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    private static List<String> rows(List<TestRequest> all) {
        return all.stream()
                .map(t -> t.route().verb() + " " + t.route().path() + " by " + t.by().name)
                .toList();
    }

    private void controllers() throws Exception {
        write("src/main/java/shop/OrderController.java", ORDERCONTROLLER);
    }

    @Test
    void mockMvcBuildersMultipartAndRequestEntityShapesReachRoutes() throws Exception {
        controllers();
        write("src/test/java/shop/MockTest.java", MOCKTEST);
        write("src/test/java/shop/Holder.java", HOLDER);
        List<String> rows = rows(new TestRequests(SourceIndex.build(root, 2)).all());
        assertEquals(
                List.of(
                        "POST /api/orders by multipartDefault",
                        "PUT /api/orders/{id} by multipartVerb",
                        "POST /api/orders by requestBuilder",
                        "GET /api/orders by chainedBuilder",
                        "GET /api/orders by exchangeShapes",
                        "POST /api/orders by exchangeShapes",
                        "PUT /api/orders/{id} by exchangeShapes",
                        "DELETE /api/orders/{id} by exchangeShapes",
                        "GET /api/orders by exchangeShapes"),
                rows);
    }

    @Test
    void restAssuredChainsBasePathsAndImportsDecideRequests() throws Exception {
        controllers();
        write("src/test/java/shop/AssuredTest.java", ASSUREDTEST);
        write("src/test/java/shop/PlainTest.java", PLAINTEST);
        write("src/test/java/shop/SingleImportTest.java", SINGLEIMPORTTEST);
        write("src/test/java/shop/ClassBaseTest.java", CLASSBASETEST);
        write("src/test/java/shop/FieldBaseTest.java", FIELDBASETEST);
        List<String> rows = rows(new TestRequests(SourceIndex.build(root, 2)).all());
        assertTrue(rows.contains("GET /api/orders by noBase"), rows.toString());
        assertTrue(rows.contains("GET /api/orders by chainBase"), rows.toString());
        assertTrue(rows.contains("GET /api/orders by fullUrlKeepsOrigin"), rows.toString());
        assertTrue(rows.contains("POST /api/orders by requests"), rows.toString());
        assertTrue(rows.contains("GET /api/orders by fromClass"), rows.toString());
        assertTrue(rows.contains("GET /api/orders by localBase"), rows.toString());
        assertTrue(rows.contains("GET /api/orders by fieldBase"), rows.toString());
        assertFalse(rows.stream().anyMatch(r -> r.contains(" by overlined")), rows.toString());
        assertTrue(rows.contains("GET /api/orders by given"), rows.toString());
        assertFalse(rows.stream().anyMatch(r -> r.contains(" by plain")), rows.toString());
        assertFalse(rows.stream().anyMatch(r -> r.contains(" by bare")), rows.toString());
        assertFalse(rows.stream().anyMatch(r -> r.contains(" by noArgVerb")), rows.toString());
        assertFalse(rows.stream().anyMatch(r -> r.contains(" by helperWins")), rows.toString());
    }
}
