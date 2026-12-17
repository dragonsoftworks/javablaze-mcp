package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

class RouteCallersTest {

    private static void write(Path root, String rel, String text) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    private static Grammar project(Path root) throws Exception {
        write(root, "pom.xml", "<project><artifactId>spring-boot</artifactId></project>");
        write(
                root,
                "p/OrderController.java",
                "package p;\n@RestController\npublic class OrderController {\n"
                        + "  @GetMapping(\"/orders/{id}\")\n"
                        + "  public String show(String id) { return id; }\n"
                        + "  RouterFunction<ServerResponse> r() {\n"
                        + "    return route().GET(\"/fn\", this::fn).build();\n"
                        + "  }\n"
                        + "  Mono<ServerResponse> fn(ServerRequest r) { return null; }\n"
                        + "}");
        write(
                root,
                "p/Money.java",
                "package p; public class Money { public boolean same(Object o) { return true; } }");
        write(root, "p/Customer.java", "package p; public class Customer { String name; }");
        write(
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
    void callersListsTheRouteOfAHandler(@TempDir Path root) throws Exception {
        Grammar ask = project(root);
        String out = ask.answer("callers OrderController.show");
        assertTrue(out.contains("route GET /orders/{id} ["), out);
        assertFalse(out.contains("Found 0"), out);
        String fn = ask.answer("callers OrderController.fn");
        assertTrue(fn.contains("route GET /fn ["), fn);
    }

    @Test
    void methodRefOfAnotherTypeIsNotAnUntaggedCaller(@TempDir Path root) throws Exception {
        String out = project(root).answer("impact Money.same");
        for (String line : out.split("\n")) {
            if (line.contains("Use.java:4") || line.contains("Use.java:5")) {
                assertTrue(line.contains("(by name)"), line);
            }
        }
    }
}
