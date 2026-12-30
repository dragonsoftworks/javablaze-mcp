package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class GeneratedTest {

    private static final String API =
            "package p;\n"
                    + "import org.springframework.web.bind.annotation.*;\n"
                    + "public interface OrderApi {\n"
                    + "  String PATH_LIST = \"/orders\";\n"
                    + "  @RequestMapping(method = RequestMethod.GET, value = OrderApi.PATH_LIST)\n"
                    + "  String list();\n"
                    + "}\n";

    private static void controller(Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/OrderController.java",
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController\n"
                        + "public class OrderController implements OrderApi {\n"
                        + "  public String list() { return \"\"; }\n"
                        + "}\n");
    }

    private static String ask(Path root, String q) throws Exception {
        return new Grammar(SourceIndex.build(root, 2)).answer(q);
    }

    @Test
    void generatedInterfaceGivesRoutesAtOverrideAndNoRows(@TempDir Path root) throws Exception {
        Fixtures.write(root, "build/generated/src/main/java/p/OrderApi.java", API);
        controller(root);
        String routes = ask(root, "entry_points");
        assertTrue(routes.contains("/orders"), routes);
        assertTrue(routes.contains("OrderController.java:5"), routes);
        assertFalse(routes.contains("OrderApi.java"), routes);
        assertFalse(ask(root, "search OrderApi").contains("OrderApi.java"), "search");
    }

    @Test
    void interfaceUnderSrcMainAlsoServesAtItsController(@TempDir Path root) throws Exception {
        Fixtures.write(root, "src/main/java/p/OrderApi.java", API);
        controller(root);
        String routes = ask(root, "entry_points");
        assertTrue(routes.contains("GET /orders -> OrderController.list"), routes);
        assertTrue(routes.contains("OrderController.java:5"), routes);
        assertFalse(routes.contains("OrderApi.java"), routes);
    }

    @Test
    void onlyTheSameParameterOverrideGetsTheGeneratedRoute(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "build/generated/src/main/java/p/OrderApi.java",
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "public interface OrderApi {\n"
                        + "  @GetMapping(\"/orders\")\n"
                        + "  String get(String id);\n"
                        + "}\n");
        Fixtures.write(
                root,
                "src/main/java/p/OrderController.java",
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController\n"
                        + "public class OrderController implements OrderApi {\n"
                        + "  public String get(String id) { return id; }\n"
                        + "  public String get(Long id) { return null; }\n"
                        + "}\n");
        String routes = ask(root, "entry_points routes");
        int first = routes.indexOf("GET /orders -> OrderController.get");
        assertTrue(first >= 0, routes);
        assertTrue(first == routes.lastIndexOf("GET /orders -> OrderController.get"), routes);
    }

    @Test
    void aGenericParameterStillOverridesTheGeneratedRoute(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "build/generated/src/main/java/p/OrderApi.java",
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "public interface OrderApi<T> {\n"
                        + "  @GetMapping(\"/orders\")\n"
                        + "  T get(T id);\n"
                        + "}\n");
        Fixtures.write(
                root,
                "src/main/java/p/OrderController.java",
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController\n"
                        + "public class OrderController implements OrderApi<Order> {\n"
                        + "  public Order get(Order id) { return id; }\n"
                        + "}\n");
        Fixtures.write(root, "src/main/java/p/Order.java", "package p; public class Order {}");
        String routes = ask(root, "entry_points routes");
        assertTrue(routes.contains("GET /orders -> OrderController.get"), routes);
    }

    @Test
    void otherBuildFoldersStaySkipped(@TempDir Path root) throws Exception {
        Fixtures.write(root, "build/classes/p/OrderApi.java", API);
        controller(root);
        String routes = ask(root, "entry_points");
        assertFalse(routes.contains("/orders"), routes);
    }

    @Test
    void ignoredBuildGeneratedIsReadAndWatched(@TempDir Path root) throws Exception {
        Fixtures.write(root, ".gitignore", "build/\n");
        Fixtures.write(root, "build.gradle", "\n");
        Fixtures.write(root, "build/generated/src/main/java/p/OrderApi.java", API);
        controller(root);
        git(root, "init", "-q");
        git(root, "add", ".");
        git(root, "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-m", "x");
        String routes = ask(root, "entry_points");
        assertTrue(routes.contains("/orders"), routes);
        assertFalse(routes.contains("OrderApi.java"), routes);
        Fixtures.write(
                root,
                "build/generated/src/main/java/p/OrderApi.java",
                API.replace("/orders", "/orders2")
                        .replace("PATH_LIST = \"/orders\"", "PATH_LIST = \"/orders2\""));
        SourceIndex index = SourceIndex.build(root, 2);
        assertTrue(new Grammar(index).answer("entry_points").contains("/orders2"));
    }

    private static void git(Path root, String... args) throws Exception {
        String[] cmd = new String[args.length + 1];
        cmd[0] = "git";
        System.arraycopy(args, 0, cmd, 1, args.length);
        new ProcessBuilder(cmd).directory(root.toFile()).inheritIO().start().waitFor();
    }
}
