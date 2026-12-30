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

/** The values, verbs and paths of test request expressions. */
class TestValuesTest {

    private static final String CONTROLLER =
            """
            package shop;
            import org.springframework.web.bind.annotation.*;
            @RestController
            class OrderController {
              @GetMapping("/") void root() {}
              @GetMapping("/api/orders") void orders() {}
              @GetMapping("/api/orders/{id}") void one() {}
              @PostMapping("/api/orders") void create() {}
              @PutMapping("/api/orders/{id}") void put() {}
              @DeleteMapping("/api/orders/{id}") void del() {}
              @PatchMapping("/api/orders/{id}") void patch() {}
            }
            """;

    private static final String PATHSTEST =
            """
            package shop;
            import org.junit.jupiter.api.Test;
            import org.springframework.test.web.servlet.assertj.MockMvcTester;
            class PathsTest {
              MockMvcTester mvc;
              @Test void scheme() { mvc.get().uri("https://example.com/api/orders"); }
              @Test void noPath() { mvc.get().uri("http://example.com"); }
              @Test void noPathQuery() { mvc.get().uri("https://example.com?x=1"); }
              @Test void hostOnly() { mvc.get().uri("http://example.com?x=1"); }
              @Test void protocolRelative() { mvc.get().uri("//example.com/api/orders/7"); }
              @Test void protocolRelativeOnly() { mvc.get().uri("//example.com"); }
              @Test void relative() { mvc.get().uri("api/orders"); }
              @Test void fragment() { mvc.get().uri("/api/orders#top"); }
              @Test void queryAndFragment() { mvc.get().uri("/api/orders/{id}?a=1#top"); }
              @Test void bothMarkers() { mvc.get().uri("/api/orders#f?a=1"); }
              @Test void digitScheme() { mvc.get().uri("1http://x/api/orders"); }
              @Test void badScheme() { mvc.get().uri("h_ttp://x/api/orders"); }
              @Test void emptyScheme() { mvc.get().uri("://x/api/orders"); }
              @Test void plusScheme() { mvc.get().uri("a+b://x/api/orders"); }
              @Test void upperScheme() { mvc.get().uri("A://x/api/orders"); }
              @Test void empty() { mvc.get().uri(""); }
              @Test void onlyQuery() { mvc.get().uri("?q=1"); }
              @Test void onlyFragment() { mvc.get().uri("#f"); }
            }
            """;

    private static final String VERBS =
            """
            package shop;
            class Verbs {
              static final String POST = "POST";
              static final String CUSTOM = "NOPE";
              static String mutable = "PUT";
            }
            """;

    private static final String VERBSTEST =
            """
            package shop;
            import org.junit.jupiter.api.Test;
            import org.springframework.http.HttpMethod;
            import org.springframework.test.web.servlet.assertj.MockMvcTester;
            class VerbsTest {
              static final String DELETE = "delete";
              static final String BAD = "NOPE";
              MockMvcTester mvc;
              @Test void literal() { mvc.method("post").uri("/api/orders"); }
              @Test void literalBad() { mvc.method("NOPE").uri("/api/orders"); }
              @Test void qualEnum() { mvc.method(HttpMethod.PUT).uri("/api/orders/{id}"); }
              @Test void qualConst() { mvc.method(Verbs.POST).uri("/api/orders"); }
              @Test void qualBad() { mvc.method(Verbs.CUSTOM).uri("/api/orders"); }
              @Test void simpleConst() { mvc.method(DELETE).uri("/api/orders/{id}"); }
              @Test void simpleBad() { mvc.method(BAD).uri("/api/orders"); }
              @Test void mutable() { mvc.method(Verbs.mutable).uri("/api/orders/{id}"); }
              @Test void helper() { send(HttpMethod.PATCH, "/api/orders/{id}"); }
              @Test void verbHelper() { mvc.method(verb()).uri("/api/orders/{id}"); }
              @Test void localVerb() {
                String value = "PATCH";
                mvc.method(value).uri("/api/orders/{id}");
              }
              @Test void unknownVerb() { mvc.method(badVerb()).uri("/api/orders/{id}"); }
              void send(HttpMethod method, String path) {
                mvc.method(method).uri(path);
              }
              String verb() { return "delete"; }
              String badVerb() { return "NOPE"; }
            }
            """;

    private static final String CALLS =
            """
            package shop;
            import org.springframework.test.web.servlet.assertj.MockMvcTester;
            class Calls {
              MockMvcTester mvc;
              String pair(String a, String b) { return a + b; }
              String one(String a) { return a; }
              String fixed() { return "/api/orders"; }
              String noReturn(boolean x) {
                if (x) { return "/api/orders"; }
                return "/api/orders";
              }
              String callsUnknown() { return unknown(); }
              String cycleA() { return cycleB(); }
              String cycleB() { return cycleA(); }
              String d1() { return d2(); }
              String d2() { return d3(); }
              String d3() { return d4(); }
              String d4() { return d5(); }
              String d5() { return d6(); }
              String d6() { return d7(); }
              String d7() { return d8(); }
              String d8() { return "/api/orders"; }
              String e1() { return e2(); }
              String e2() { return e3(); }
              String e3() { return e4(); }
              String e4() { return e5(); }
              String e5() { return e6(); }
              String e6() { return e7(); }
              String e7() { return e8(); }
              String e8() { return e9(); }
              String e9() { return "/api/orders"; }
              void use() {
                mvc.get().uri(pair("/api", "/orders"));
                mvc.get().uri(pair("/api"));
                mvc.get().uri(one(fixed()));
                mvc.get().uri(fixed());
                mvc.get().uri(one("/api/orders"));
                mvc.get().uri(noReturn(true));
                mvc.get().uri(callsUnknown());
                mvc.get().uri(cycleA());
                mvc.get().uri(d1());
                mvc.get().uri(e1());
              }
              void unused() {}
            }
            """;

    private static final String ONLY =
            """
            package shop;
            import org.junit.jupiter.api.Test;
            import org.springframework.test.web.servlet.assertj.MockMvcTester;
            class Only {
              MockMvcTester mvc;
              @Test void missing() { mvc.get().uri(Nope.value); }
              @Test void missingCall() { mvc.get().uri(Other.path()); }
              @Test void alias() { mvc.get().uri("/api/orders"); }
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
        write("src/main/java/shop/Controller.java", CONTROLLER);
    }

    @Test
    void originsSchemesQueriesFragmentsAndRelativePathsFormPaths() throws Exception {
        controllers();
        write("src/test/java/shop/PathsTest.java", PATHSTEST);
        List<String> rows = rows(new TestRequests(SourceIndex.build(root, 2)).all());
        assertEquals(
                List.of(
                        "GET /api/orders by scheme",
                        "GET /api/orders/{id} by protocolRelative",
                        "GET /api/orders by relative",
                        "GET /api/orders by fragment",
                        "GET /api/orders/{id} by queryAndFragment",
                        "GET /api/orders by bothMarkers",
                        "GET /api/orders by plusScheme",
                        "GET /api/orders by upperScheme"),
                rows);
    }

    @Test
    void verbsFromLiteralsConstantsHelpersAndParametersReachRoutes() throws Exception {
        controllers();
        write("src/test/java/shop/Verbs.java", VERBS);
        write("src/test/java/shop/VerbsTest.java", VERBSTEST);
        List<String> rows = rows(new TestRequests(SourceIndex.build(root, 2)).all());
        assertEquals(
                List.of(
                        "POST /api/orders by literal",
                        "PUT /api/orders/{id} by qualEnum",
                        "POST /api/orders by qualConst",
                        "DELETE /api/orders/{id} by simpleConst",
                        "PATCH /api/orders/{id} by helper",
                        "DELETE /api/orders/{id} by verbHelper",
                        "PATCH /api/orders/{id} by localVerb"),
                rows);
    }

    @Test
    void helperBodiesSubstituteArgumentsAndStopAtCyclesAndDepth() throws Exception {
        controllers();
        write("src/test/java/shop/Calls.java", CALLS);
        List<String> rows = rows(new TestRequests(SourceIndex.build(root, 2)).all());
        assertTrue(rows.stream().filter(r -> r.endsWith(" by use")).count() >= 2, rows.toString());
        assertTrue(rows.contains("GET /api/orders by use"), rows.toString());
        assertTrue(rows.stream().noneMatch(r -> r.contains(" by unused")), rows.toString());
    }

    @Test
    void anUnknownTypeNameStillMatchesNothing() throws Exception {
        controllers();
        write("src/test/java/shop/Only.java", ONLY);
        List<String> rows = rows(new TestRequests(SourceIndex.build(root, 2)).all());
        assertFalse(rows.stream().anyMatch(r -> r.contains("missing")), rows.toString());
        assertEquals(List.of("GET /api/orders by alias"), rows);
    }
}
