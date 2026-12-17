package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

class InheritedRoutesTest {

    private static void write(Path root, String name, String body) throws Exception {
        Path p = root.resolve("src/main/java/p/" + name + ".java");
        Files.createDirectories(p.getParent());
        Files.writeString(
                p, "package p;\nimport org.springframework.web.bind.annotation.*;\n" + body + "\n");
    }

    private static String routes(Path root) throws Exception {
        return new Grammar(SourceIndex.build(root, 2)).answer("entry_points");
    }

    @Test
    void prefixAndConstantsComeFromTheSupertypeChain(@TempDir Path root) throws Exception {
        write(
                root,
                "BaseApi",
                "@RequestMapping(\"/api\")\n"
                        + "public abstract class BaseApi { static final String API_URL = \"/api\"; }");
        write(
                root,
                "BaseOrders",
                "public abstract class BaseOrders extends BaseApi {\n"
                        + "  static final String RESOURCE_URL = \"/orders\";\n}");
        write(
                root,
                "OrderController",
                "@RestController\n"
                        + "public class OrderController extends BaseOrders {\n"
                        + "  @DeleteMapping(\"/{id}\") void drop() {}\n"
                        + "  @PostMapping(RESOURCE_URL + \"/start\") void start() {}\n}");
        write(
                root,
                "OrderV2Controller",
                "@RestController\n"
                        + "@RequestMapping(RESOURCE_URL)\n"
                        + "public class OrderV2Controller extends BaseApi {\n"
                        + "  static final String RESOURCE_URL = API_URL + \"/v2/orders\";\n"
                        + "  @GetMapping(\"/{id}\") void get() {}\n}");
        String r = routes(root);
        assertTrue(r.contains("DELETE /api/{id}"), r);
        assertTrue(r.contains("POST /api/orders/start"), r);
        assertTrue(r.contains("GET /api/v2/orders/{id}"), r);
    }

    @Test
    void ambiguousSupertypeNameInheritsNothing(@TempDir Path root) throws Exception {
        write(root, "Base", "@RequestMapping(\"/one\") public abstract class Base {}");
        Path other = root.resolve("src/main/java/q/Base.java");
        Files.createDirectories(other.getParent());
        Files.writeString(
                other,
                "package q;\nimport org.springframework.web.bind.annotation.*;\n"
                        + "@RequestMapping(\"/two\") public abstract class Base {}\n");
        write(
                root,
                "C",
                "@RestController public class C extends Base {\n"
                        + "  @GetMapping(\"/x\") void x() {}\n}");
        String r = routes(root);
        assertTrue(r.contains("GET /x"), r);
        assertFalse(r.contains("/one/x") || r.contains("/two/x"), r);
    }

    @Test
    void constantsOfAnotherClassFoldIntoPaths(@TempDir Path root) throws Exception {
        write(
                root,
                "Urls",
                "public class Urls { public static final String BASE = \"/api\";\n"
                        + "  public static final String ORDERS = BASE + \"/orders\"; }");
        write(
                root,
                "Api",
                "public interface Api { String ITEMS = \"/items\"; }");
        write(
                root,
                "OrderController",
                "@RestController\n"
                        + "@RequestMapping(Urls.ORDERS)\n"
                        + "public class OrderController {\n"
                        + "  @GetMapping(Api.ITEMS + \"/{id}\") void get() {}\n"
                        + "  @GetMapping(Urls.Missing.X) void lost() {}\n}");
        String r = routes(root);
        assertTrue(r.contains("GET /api/orders/items/{id}"), r);
        assertFalse(r.contains("Missing"), r);
    }
}
