package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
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
        assertFalse(FlatRows.of(out).contains("Use.java:4"), out);
        assertFalse(FlatRows.of(out).contains("Use.java:5"), out);
    }

    private static Grammar sameNamed(Path root) throws Exception {
        Fixtures.write(root, "pom.xml", "<project><artifactId>spring-boot</artifactId></project>");
        Fixtures.write(
                root,
                "p/UserController.java",
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController\n"
                        + "public class UserController {\n"
                        + "  PHelper helper;\n"
                        + "  @GetMapping(\"/p/u/l\") public String list() { return helper.p(); }\n"
                        + "  String call() { return list(); }\n"
                        + "}");
        Fixtures.write(
                root,
                "q/UserController.java",
                "package q;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController\n"
                        + "public class UserController {\n"
                        + "  QHelper helper;\n"
                        + "  @GetMapping(\"/q/u/l\") public String list() { return helper.q(); }\n"
                        + "  String call() { return list(); }\n"
                        + "}");
        Fixtures.write(
                root,
                "p/PHelper.java",
                "package p; public class PHelper { String p() { return \"\"; } }");
        Fixtures.write(
                root,
                "q/QHelper.java",
                "package q; public class QHelper { String q() { return \"\"; } }");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void aRouteLinksToTheControllerInItsOwnFile(@TempDir Path root) throws Exception {
        Grammar g = sameNamed(root);
        String calls = g.answer("calls GET /p/u/l");
        assertTrue(calls.contains("PHelper.p()"), calls);
        assertFalse(calls.contains("QHelper.q()"), calls);
        String used = g.answer("used_by GET /p/u/l");
        assertTrue(used.contains("p/UserController.java"), used);
        assertFalse(used.contains("q/UserController.java"), used);
    }

    @Test
    void aWebCallToAnInterfaceRouteReachesItsOverride(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Api.java",
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "public interface Api {\n"
                        + "  @GetMapping(\"/items\") String list();\n"
                        + "}");
        Fixtures.write(
                root,
                "p/Impl.java",
                "package p;\n"
                        + "public class Impl implements Api {\n"
                        + "  public String list() { return \"\"; }\n"
                        + "  public String list(int n) { return \"\"; }\n"
                        + "}");
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(
                root,
                "web/src/app.ts",
                "export const load = async () => await fetch('/items');\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String r = g.answer("used_by Impl.list()");
        assertTrue(r.contains("web/src/app.ts:1  GET /items"), r);
        String overload = g.answer("used_by Impl.list(int)");
        assertFalse(overload.contains("web/src/app.ts"), overload);
    }

    @Test
    void aNestedRouteOwnerMatchesOnlyItsOwnType(@TempDir Path root) throws Exception {
        Fixtures.write(root, "pom.xml", "<project><artifactId>spring-boot</artifactId></project>");
        for (String pkg : new String[] {"p", "q"}) {
            String helper = "p".equals(pkg) ? "PHelper" : "QHelper";
            String call = "p".equals(pkg) ? "p" : "q";
            Fixtures.write(
                    root,
                    pkg + "/Outer.java",
                    "package "
                            + pkg
                            + ";\n"
                            + "import org.springframework.web.bind.annotation.*;\n"
                            + "public class Outer {\n"
                            + "  @RestController public static class Inner {\n"
                            + "    "
                            + helper
                            + " helper;\n"
                            + "    @GetMapping(\"/"
                            + pkg
                            + "/n\") public String go() { return helper."
                            + call
                            + "(); }\n"
                            + "  }\n"
                            + "}");
            Fixtures.write(
                    root,
                    pkg + "/" + helper + ".java",
                    "package "
                            + pkg
                            + "; public class "
                            + helper
                            + " { String "
                            + call
                            + "() { return \"\"; } }");
        }
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String calls = g.answer("calls GET /p/n");
        assertTrue(calls.contains("PHelper.p()"), calls);
        assertFalse(calls.contains("QHelper.q()"), calls);
    }
}
