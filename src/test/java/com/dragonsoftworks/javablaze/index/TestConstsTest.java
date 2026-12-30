package com.dragonsoftworks.javablaze.index;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.TestRequests.TestRequest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Constants, locals, returned paths and method lookup of test request expressions. */
class TestConstsTest {

    private static final String CONTROLLER =
            """
            package shop;
            import org.springframework.web.bind.annotation.*;
            @RestController
            class Controller {
              @GetMapping("/api/orders") void orders() {}
              @GetMapping("/api/orders/{id}") void one() {}
              @GetMapping("/api/items") void items() {}
              @GetMapping("/api/v1/orders/{id}/ship") void ship() {}
              @GetMapping("/api/outer/y") void outer() {}
              @GetMapping("/api/nested/x") void nested() {}
            }
            """;

    private static final String CONSTS =
            """
            package shop;
            public class Consts {
              public static final String API = "/api";
              public static final String ORDERS = API + "/orders/{id}";
              public static final String ITEMS = API + "/items";
              public static final String UNKNOWN = API + missing();
              public static final String LEFT_UNKNOWN = missing() + "/orders";
              public static final String CALL = new String("/api/orders");
              public static final String QUAL = Consts.API + "/items";
              public static final String OTHER = "/api/v1";
              public static final String OTHER_REF = Consts.OTHER + "/orders/{id}/ship";
              public static final String CYCLE_A = CYCLE_B + "";
              public static final String CYCLE_B = CYCLE_A;
              public static final int NUMBER = 5;
              public static String NOT_FINAL = "/api/orders";
              public static String helper() { return "/api/orders"; }
              public static String two(String a, String b) { return a + b; }
              public static String staticHelper() { return "/api/items"; }
            }
            """;

    private static final String BASE =
            """
            package shop;
            interface Paths { String BASE = "/api"; }
            class Base implements Paths {
              static final String INHERITED = BASE + "/outer/y";
            }
            class Child extends Base {
              static final String DEEP = INHERITED;
              String inherited() { return "/api/orders"; }
            }
            """;

    private static final String OUTER =
            """
            package shop;
            class Outer {
              static final String ROOT = "/api";
              static class Inner {
                static final String INNER = ROOT + "/nested/x";
              }
            }
            """;

    private static final String IMPORTS =
            """
            package shop;
            import static shop.Consts.*;
            import static shop.Missing.*;
            class Imports {
              static final String DEMAND = ORDERS;
              static final String SINGLE = Consts.ITEMS;
              static final String MISSING_SINGLE = NOPE;
            }
            """;

    private static final String OPEN =
            """
            class Open {
              static final String NONE = "/api/orders";
            }
            """;

    private static final String USETEST =
            """
            package shop;
            import static shop.Consts.ORDERS;
            import static shop.Consts.two;
            import static shop.Consts.staticHelper;
            import org.junit.jupiter.api.Test;
            import org.springframework.test.web.servlet.assertj.MockMvcTester;
            class UseTest {
              MockMvcTester mvc;
              Consts consts;
              @Test void constants() {
                mvc.get().uri(Consts.ITEMS);
                mvc.get().uri(Consts.QUAL);
                mvc.get().uri(Consts.OTHER_REF);
                mvc.get().uri(Consts.UNKNOWN);
                mvc.get().uri(Consts.LEFT_UNKNOWN);
                mvc.get().uri(Consts.CALL);
                mvc.get().uri(Consts.CYCLE_A);
                mvc.get().uri(Consts.NUMBER);
                mvc.get().uri(Consts.NOT_FINAL);
                mvc.get().uri(ORDERS);
                mvc.get().uri(two(Consts.API, "/orders/{id}"));
                mvc.get().uri(two(missing(), "/orders"));
                mvc.get().uri(staticHelper());
                mvc.get().uri(consts.helper());
                mvc.get().uri(Consts.staticHelper());
                mvc.get().uri(new Consts().helper());
                mvc.get().uri(Child.DEEP);
                mvc.get().uri(Outer.Inner.INNER);
                mvc.get().uri(new Imports());
                mvc.get().uri(new Open());
                mvc.get().uri(missing());
              }
            }
            """;

    private static final String HELPERS =
            """
            package shop;
            public class Helpers {
              public static String root() { return "/api"; }
              public static String join(String a, String b) { return a + b; }
              public static String noBody(boolean x) {
                if (x) { return "/api/orders"; }
                return "/api/items";
              }
              public static String loop() { return loop2(); }
              public static String loop2() { return loop(); }
            }
            """;

    private static final String LOCALSTEST =
            """
            package shop;
            import org.junit.jupiter.api.Test;
            import org.springframework.test.web.servlet.assertj.MockMvcTester;
            class LocalsTest {
              MockMvcTester mvc;
              Helpers helpers;
              Child child;
              Missing missing;
              @Test void locals() {
                String base = "/api";
                String both = base + "/items";
                String lost = base + missing();
                String empty = missing();
                mvc.get().uri(base);
                mvc.get().uri(both);
                mvc.get().uri(lost);
                mvc.get().uri(empty);
                mvc.get().uri(Helpers.join(base, "/orders"));
                mvc.get().uri(Helpers.join(base, missing()));
                mvc.get().uri(Helpers.root());
                mvc.get().uri(Helpers.noBody(true));
                mvc.get().uri(Helpers.loop());
                mvc.get().uri(helpers.root());
                mvc.get().uri(child.inherited());
                mvc.get().uri(missing.call());
              }
              String helper(String p) { return "/api" + p; }
              @Test void helperCalls() {
                mvc.get().uri(helper("/orders"));
                mvc.get().uri(helper(missing()));
                mvc.get().uri(helper("/items", "/x"));
              }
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

    private void assertAsked(String expected, String by) throws Exception {
        List<String> rows = rows(new TestRequests(SourceIndex.build(root, 2)).all());
        assertTrue(
                rows.stream()
                        .anyMatch(r ->
                                r.startsWith(expected + " by ") && r.contains(" by " + by + ":")),
                expected + " by " + by + "\n" + rows);
    }

    private void assertNotAsked(String path, String by) throws Exception {
        List<String> rows = rows(new TestRequests(SourceIndex.build(root, 2)).all());
        assertTrue(
                rows.stream()
                        .noneMatch(
                                r -> r.startsWith(path + " by ") && r.contains(" by " + by + ":")),
                path + " by " + by + "\n" + rows);
    }

    private void controllers() throws Exception {
        write("src/main/java/shop/Controller.java", CONTROLLER);
    }

    @Test
    void qualifiedImportedInheritedAndCyclicConstantsResolve(@TempDir Path root) throws Exception {
        controllers();
        write("src/test/java/shop/Consts.java", CONSTS);
        write("src/test/java/shop/Base.java", BASE);
        write("src/test/java/shop/Outer.java", OUTER);
        write("src/test/java/shop/Imports.java", IMPORTS);
        write("src/test/java/shop/Open.java", OPEN);
        write("src/test/java/shop/UseTest.java", USETEST);
        assertAsked("GET /api/items", "constants");
        assertAsked("GET /api/orders/{id}", "constants");
        assertAsked("GET /api/v1/orders/{id}/ship", "constants");
        assertAsked("GET /api/outer/y", "constants");
        assertAsked("GET /api/nested/x", "constants");
        assertNotAsked("/api/orders", "constants");
    }

    @Test
    void localsReturnedPathsAndHelpersResolveTheirReceiverTypes(@TempDir Path root)
            throws Exception {
        controllers();
        write("src/test/java/shop/Helpers.java", HELPERS);
        write("src/test/java/shop/LocalsTest.java", LOCALSTEST);
        assertAsked("GET /api/items", "locals");
        assertAsked("GET /api/orders", "locals");
        assertAsked("GET /api/orders", "helperCalls");
        assertNotAsked("/api/orders", "locals");
    }
}
