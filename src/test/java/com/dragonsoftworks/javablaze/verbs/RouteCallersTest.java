package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class RouteCallersTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(root, "pom.xml", "<project><artifactId>spring-boot</artifactId></project>");
        Fixtures.write(
                root,
                "p/OrderController.java",
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController\n"
                        + "public class OrderController {\n"
                        + "  @GetMapping(\"/orders/{id}\")\n"
                        + "  public String show(String id) { return id; }\n"
                        + "  RouterFunction<ServerResponse> r() {\n"
                        + "    return route().GET(\"/fn\", this::fn).build();\n"
                        + "  }\n"
                        + "  Mono<ServerResponse> fn(ServerRequest r) { return null; }\n"
                        + "}");
        Fixtures.write(
                root,
                "p/Money.java",
                "package p; public class Money { public boolean same(Object o) { return true; } }");
        Fixtures.write(
                root, "p/Customer.java", "package p; public class Customer { String name; }");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use {\n"
                        + "  boolean a(Money m, Object o) { return m.same(o); }\n"
                        + "  void b(java.util.List<Customer> l, Money m) {\n"
                        + "    l.stream().anyMatch(Customer::same);\n"
                        + "    l.stream().anyMatch(String::same);\n"
                        + "  }\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void usedByARouteStartsAtItsHandler(@TempDir Path root) throws Exception {
        String out = project(root).answer("used_by GET /orders/{id}");
        assertTrue(out.startsWith("target  OrderController.show"), out);
        assertFalse(out.contains("route GET"), out);
    }

    @Test
    void methodRefOfAnotherTypeIsNotAUser(@TempDir Path root) throws Exception {
        String out = project(root).answer("used_by Money.same");
        assertTrue(out.contains("Use.java:2"), out);
        assertFalse(out.contains("Use.java:4"), out);
        assertFalse(out.contains("Use.java:5"), out);
    }
}
